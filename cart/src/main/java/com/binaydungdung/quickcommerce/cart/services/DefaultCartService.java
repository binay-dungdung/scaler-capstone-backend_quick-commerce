package com.binaydungdung.quickcommerce.cart.services;

import com.binaydungdung.quickcommerce.cart.api.CartDetails;
import com.binaydungdung.quickcommerce.cart.api.CartFailure;
import com.binaydungdung.quickcommerce.cart.api.CartItemDetails;
import com.binaydungdung.quickcommerce.cart.api.CartService;
import com.binaydungdung.quickcommerce.cart.api.ItemAvailability;
import com.binaydungdung.quickcommerce.cart.api.SetItemQuantityCommand;
import com.binaydungdung.quickcommerce.cart.models.Cart;
import com.binaydungdung.quickcommerce.cart.models.CartItem;
import com.binaydungdung.quickcommerce.cart.repositories.CartRepository;
import com.binaydungdung.quickcommerce.catalog.api.CatalogService;
import com.binaydungdung.quickcommerce.catalog.api.ProductDetails;
import com.binaydungdung.quickcommerce.catalog.api.ProductId;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.inventory.api.Availability;
import com.binaydungdung.quickcommerce.inventory.api.InventoryService;
import com.binaydungdung.quickcommerce.inventory.api.ProductAvailability;
import com.binaydungdung.quickcommerce.shared.domain.money.Money;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreNetworkService;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * A cart is changed only while its row is locked, so two devices of one customer never overwrite each other. Reading
 * a cart asks the catalog for today's prices and the inventory for availability, one call each for all items.
 */
@Service
@Transactional(readOnly = true)
public class DefaultCartService implements CartService {

    private static final Comparator<Map.Entry<UUID, CartItem>> IN_ADDED_ORDER =
            Comparator.comparing((Map.Entry<UUID, CartItem> entry) -> entry.getValue().getAddedAt())
                    .thenComparing(Map.Entry::getKey);

    private final CartRepository carts;
    private final StoreNetworkService stores;
    private final CatalogService catalog;
    private final InventoryService inventory;
    private final Clock clock;

    public DefaultCartService(CartRepository carts, StoreNetworkService stores, CatalogService catalog,
                              InventoryService inventory, Clock clock) {
        this.carts = carts;
        this.stores = stores;
        this.catalog = catalog;
        this.inventory = inventory;
        this.clock = clock;
    }

    @Override
    public CartDetails getCart(AccountId accountId) {
        return carts.findByAccountId(accountId.value()).map(this::details).orElseGet(CartDetails::none);
    }

    @Override
    @Transactional
    public Result<CartDetails, CartFailure> setItemQuantity(SetItemQuantityCommand command) {
        boolean storeIsActive = stores.findDarkStore(command.storeId())
                .filter(store -> store.status() == StoreStatus.ACTIVE)
                .isPresent();
        if (!storeIsActive) {
            return Result.failure(new CartFailure.UnknownStore(command.storeId()));
        }
        ProductDetails product = catalog.findProduct(command.productId()).orElse(null);
        if (product == null) {
            return Result.failure(new CartFailure.UnknownProduct(command.productId()));
        }
        if (command.quantity() > product.maxPerOrder()) {
            return Result.failure(new CartFailure.AboveMaxPerOrder(command.productId(), product.maxPerOrder()));
        }

        UUID accountId = command.accountId().value();
        UUID storeId = command.storeId().value();
        UUID productId = command.productId().value();
        Instant now = clock.instant();
        carts.createIfMissing(Cart.start(accountId, storeId, now));
        Cart cart = carts.lockByAccountId(accountId).orElseThrow();
        if (!cart.hasRoomFor(productId)) {
            return Result.failure(new CartFailure.CartFull(Cart.MAX_ITEMS));
        }
        cart.moveTo(storeId, now);
        cart.setItem(productId, product.name(), product.packSize(), command.quantity(), product.price(), now);
        return Result.success(details(cart));
    }

    @Override
    @Transactional
    public CartDetails removeItem(AccountId accountId, ProductId productId) {
        return carts.lockByAccountId(accountId.value())
                .map(cart -> {
                    cart.removeItem(productId.value(), clock.instant());
                    return details(cart);
                })
                .orElseGet(CartDetails::none);
    }

    @Override
    @Transactional
    public void emptyCart(AccountId accountId) {
        carts.deleteByAccountId(accountId.value());
    }

    /** Deletes up to {@code limit} carts not changed since the cutoff and returns how many it deleted. */
    @Transactional
    public int deleteNotChangedSince(Instant cutoff, int limit) {
        return carts.deleteNotChangedSince(cutoff, limit);
    }

    private CartDetails details(Cart cart) {
        StoreId storeId = new StoreId(cart.getStoreId());
        List<ProductId> productIds = cart.getItems().keySet().stream().map(ProductId::new).toList();
        Map<ProductId, ProductDetails> sold = catalog.findProducts(productIds).stream()
                .collect(Collectors.toMap(ProductDetails::id, Function.identity()));
        Map<ProductId, Availability> availability = sold.isEmpty() ? Map.of()
                : inventory.checkAvailability(storeId, List.copyOf(sold.keySet())).stream()
                        .collect(Collectors.toMap(ProductAvailability::productId, ProductAvailability::availability));

        List<CartItemDetails> items = cart.getItems().entrySet().stream()
                .sorted(IN_ADDED_ORDER)
                .map(entry -> {
                    ProductId productId = new ProductId(entry.getKey());
                    return item(productId, entry.getValue(), sold.get(productId), availability.get(productId));
                })
                .toList();
        Money total = items.stream()
                .filter(CartItemDetails::canBeBought)
                .map(CartItemDetails::lineTotal)
                .reduce(CartDetails.none().total(), Money::add);
        return new CartDetails(storeId, items, total,
                items.stream().anyMatch(CartItemDetails::priceChanged),
                items.stream().anyMatch(item -> !item.canBeBought()));
    }

    private static CartItemDetails item(ProductId productId, CartItem item, ProductDetails product,
                                        Availability availability) {
        if (product == null) {
            return new CartItemDetails(productId, item.getProductName(), item.getPackSize(), item.getQuantity(),
                    null, null, item.getPrice(), null, ItemAvailability.NO_LONGER_SOLD);
        }
        return new CartItemDetails(productId, product.name(), product.packSize(), item.getQuantity(),
                product.maxPerOrder(), product.price(), item.getPrice(), product.price().multiply(item.getQuantity()),
                itemAvailability(availability));
    }

    private static ItemAvailability itemAvailability(Availability availability) {
        if (availability == null) {
            return ItemAvailability.OUT_OF_STOCK;
        }
        return switch (availability) {
            case IN_STOCK -> ItemAvailability.IN_STOCK;
            case FEW_LEFT -> ItemAvailability.FEW_LEFT;
            case OUT_OF_STOCK -> ItemAvailability.OUT_OF_STOCK;
        };
    }
}