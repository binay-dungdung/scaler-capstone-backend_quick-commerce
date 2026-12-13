package com.binaydungdung.quickcommerce.cart.services;

import com.binaydungdung.quickcommerce.cart.api.CartDetails;
import com.binaydungdung.quickcommerce.cart.api.CartFailure;
import com.binaydungdung.quickcommerce.cart.api.CartItemDetails;
import com.binaydungdung.quickcommerce.cart.api.CartService;
import com.binaydungdung.quickcommerce.cart.api.ItemAvailability;
import com.binaydungdung.quickcommerce.cart.api.SetItemQuantityCommand;
import com.binaydungdung.quickcommerce.cart.configs.CartConfiguration;
import com.binaydungdung.quickcommerce.cart.models.Cart;
import com.binaydungdung.quickcommerce.catalog.api.CatalogService;
import com.binaydungdung.quickcommerce.catalog.api.ProductDetails;
import com.binaydungdung.quickcommerce.catalog.api.ProductId;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.inventory.api.Availability;
import com.binaydungdung.quickcommerce.inventory.api.InventoryService;
import com.binaydungdung.quickcommerce.inventory.api.ProductAvailability;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import com.binaydungdung.quickcommerce.shared.testing.MovableClock;
import com.binaydungdung.quickcommerce.shared.testing.TestPostgres;
import com.binaydungdung.quickcommerce.storenetwork.api.DarkStoreDetails;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreNetworkService;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static com.binaydungdung.quickcommerce.cart.TestCart.NOW;
import static com.binaydungdung.quickcommerce.cart.TestCart.newAccountId;
import static com.binaydungdung.quickcommerce.cart.TestCart.newStoreId;
import static com.binaydungdung.quickcommerce.cart.TestCart.product;
import static com.binaydungdung.quickcommerce.cart.TestCart.rupees;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The service bean on a real database, with the store, catalog and inventory modules replaced by mocks that answer
 * from the maps below. Each call commits on its own, as in the app, so the concurrency test sees what two devices
 * would. Every test uses a new account, so tests never share a cart.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({DefaultCartService.class, CartConfiguration.class})
class CartServiceDatabaseTest {

    private final AccountId binay = newAccountId();
    private final StoreId store = newStoreId();
    private final ProductDetails milk = product("Toned Milk", "27", 5);
    private final ProductDetails bread = product("Brown Bread", "45", 3);
    private final Map<ProductId, ProductDetails> catalogProducts = new ConcurrentHashMap<>();
    private final Map<ProductId, Availability> storeStock = new ConcurrentHashMap<>();
    private final DarkStoreDetails activeStore = mock(DarkStoreDetails.class);

    @MockitoBean
    private StoreNetworkService stores;
    @MockitoBean
    private CatalogService catalog;
    @MockitoBean
    private InventoryService inventory;
    @Autowired
    private CartService cartService;
    @Autowired
    private MovableClock clock;
    @Autowired
    private JdbcTemplate jdbc;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        TestPostgres.register(registry, "cart");
    }

    @BeforeEach
    void setUp() {
        clock.moveTo(NOW);
        when(activeStore.status()).thenReturn(StoreStatus.ACTIVE);
        when(stores.findDarkStore(any())).thenReturn(Optional.of(activeStore));
        when(catalog.findProduct(any())).thenAnswer(call ->
                Optional.ofNullable(catalogProducts.get(call.<ProductId>getArgument(0))));
        when(catalog.findProducts(anyCollection())).thenAnswer(call -> call.<Collection<ProductId>>getArgument(0)
                .stream().filter(catalogProducts::containsKey).map(catalogProducts::get).toList());
        when(inventory.checkAvailability(any(), anyCollection())).thenAnswer(call ->
                call.<Collection<ProductId>>getArgument(1).stream()
                        .map(id -> new ProductAvailability(id, storeStock.getOrDefault(id, Availability.IN_STOCK)))
                        .toList());
        sell(milk);
        sell(bread);
    }

    @Test
    void getCartWhenCustomerHasNoCartShouldReturnEmptyCartWithNoStore() {
        assertThat(cartService.getCart(binay)).isEqualTo(CartDetails.none());
        assertThat(cartService.getCart(binay).total()).isEqualTo(rupees("0"));
    }

    @Test
    void setItemQuantityShouldShowTodaysPriceAndStoreAvailability() {
        storeStock.put(milk.id(), Availability.FEW_LEFT);

        CartDetails cart = success(set(milk, 2));

        assertThat(cart.storeId()).isEqualTo(store);
        assertThat(cart.items()).containsExactly(new CartItemDetails(milk.id(), "Toned Milk", "500 ml", 2, 5,
                rupees("27"), rupees("27"), rupees("54"), ItemAvailability.FEW_LEFT));
        assertThat(cart.total()).isEqualTo(rupees("54"));
        assertThat(cart.pricesChanged()).isFalse();
        assertThat(cart.hasUnavailableItems()).isFalse();
        assertThat(cartService.getCart(binay)).isEqualTo(cart);
    }

    @Test
    void setItemQuantityWhenCalledTwiceShouldReturnSameCart() {
        CartDetails first = success(set(milk, 2));
        CartDetails second = success(set(milk, 2));

        assertThat(second).isEqualTo(first);
        assertThat(second.items()).singleElement().extracting(CartItemDetails::quantity).isEqualTo(2);
    }

    @Test
    void setItemQuantityWhenStoreOrProductInactiveOrQuantityOverLimitShouldFail() {
        when(stores.findDarkStore(store)).thenReturn(Optional.empty());
        assertThat(failure(set(milk, 1))).isEqualTo(new CartFailure.UnknownStore(store));

        DarkStoreDetails inactive = mock(DarkStoreDetails.class);
        when(inactive.status()).thenReturn(StoreStatus.INACTIVE);
        when(stores.findDarkStore(store)).thenReturn(Optional.of(inactive));
        assertThat(failure(set(milk, 1))).isEqualTo(new CartFailure.UnknownStore(store));

        when(stores.findDarkStore(store)).thenReturn(Optional.of(activeStore));
        ProductDetails unknown = product("Unknown", "10", 5);
        assertThat(failure(set(unknown, 1))).isEqualTo(new CartFailure.UnknownProduct(unknown.id()));
        assertThat(failure(set(bread, 4))).isEqualTo(new CartFailure.AboveMaxPerOrder(bread.id(), 3));

        assertThat(cartService.getCart(binay)).isEqualTo(CartDetails.none());
    }

    @Test
    void setItemQuantityWhenAnotherStoreShouldMoveCartAndCheckItemsThere() {
        StoreId otherStore = newStoreId();
        set(milk, 1);
        clock.moveBy(Duration.ofSeconds(1));

        CartDetails moved = success(cartService.setItemQuantity(
                new SetItemQuantityCommand(binay, otherStore, bread.id(), 1)));

        assertThat(moved.storeId()).isEqualTo(otherStore);
        assertThat(moved.items()).extracting(CartItemDetails::productId).containsExactly(milk.id(), bread.id());
        verify(inventory).checkAvailability(eq(otherStore), anyCollection());
    }

    @Test
    void getCartWhenPriceChangedShouldFlagItAndUseTodaysPriceInTotal() {
        set(milk, 2);
        sell(withPrice(milk, "29.50"));

        CartDetails cart = cartService.getCart(binay);

        CartItemDetails item = cart.items().get(0);
        assertThat(item.price()).isEqualTo(rupees("29.50"));
        assertThat(item.priceWhenAdded()).isEqualTo(rupees("27"));
        assertThat(item.lineTotal()).isEqualTo(rupees("59"));
        assertThat(cart.total()).isEqualTo(rupees("59"));
        assertThat(cart.pricesChanged()).isTrue();

        CartDetails seenAgain = success(set(milk, 2));
        assertThat(seenAgain.items().get(0).priceWhenAdded()).isEqualTo(rupees("29.50"));
        assertThat(seenAgain.pricesChanged()).isFalse();
    }

    @Test
    void getCartWhenItemsCannotBeBoughtShouldShowButNotCountThem() {
        ProductDetails eggs = product("Eggs", "60", 2);
        sell(eggs);
        set(milk, 1);
        clock.moveBy(Duration.ofSeconds(1));
        set(bread, 1);
        clock.moveBy(Duration.ofSeconds(1));
        set(eggs, 2);
        storeStock.put(bread.id(), Availability.OUT_OF_STOCK);
        catalogProducts.remove(eggs.id());

        CartDetails cart = cartService.getCart(binay);

        assertThat(cart.items()).extracting(CartItemDetails::availability).containsExactly(
                ItemAvailability.IN_STOCK, ItemAvailability.OUT_OF_STOCK, ItemAvailability.NO_LONGER_SOLD);
        assertThat(cart.items().get(2)).isEqualTo(new CartItemDetails(eggs.id(), "Eggs", "500 ml", 2, null, null,
                rupees("60"), null, ItemAvailability.NO_LONGER_SOLD));
        assertThat(cart.total()).isEqualTo(rupees("27"));
        assertThat(cart.hasUnavailableItems()).isTrue();
        assertThat(cart.pricesChanged()).isFalse();
    }

    @Test
    void getCartWhenInventoryHasNoAnswerForProductShouldShowOutOfStock() {
        set(milk, 1);
        when(inventory.checkAvailability(any(), anyCollection())).thenReturn(List.of());

        assertThat(cartService.getCart(binay).items()).extracting(CartItemDetails::availability)
                .containsExactly(ItemAvailability.OUT_OF_STOCK);
    }

    @Test
    void getCartShouldKeepItemsInOrderFirstAdded() {
        set(bread, 1);
        clock.moveBy(Duration.ofMinutes(1));
        set(milk, 1);
        clock.moveBy(Duration.ofMinutes(1));
        set(bread, 2);

        assertThat(cartService.getCart(binay).items()).extracting(CartItemDetails::productId)
                .containsExactly(bread.id(), milk.id());
    }

    @Test
    void removeItemAndEmptyCartShouldRemoveItems() {
        set(milk, 1);
        set(bread, 1);

        assertThat(cartService.removeItem(binay, milk.id()).items()).extracting(CartItemDetails::productId)
                .containsExactly(bread.id());
        assertThat(cartService.removeItem(binay, milk.id()).items()).hasSize(1);

        cartService.emptyCart(binay);
        assertThat(cartService.getCart(binay)).isEqualTo(CartDetails.none());
        assertThat(cartService.removeItem(binay, bread.id())).isEqualTo(CartDetails.none());
        cartService.emptyCart(binay);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM cart.carts WHERE account_id = ?", Integer.class,
                binay.value())).isZero();
    }

    @Test
    void setItemQuantityWhenCartIsFullShouldRefuseNewProduct() {
        for (int i = 0; i < Cart.MAX_ITEMS; i++) {
            ProductDetails product = product("Product " + i, "10", 5);
            sell(product);
            success(set(product, 1));
        }
        ProductDetails oneMore = product("One more", "10", 5);
        sell(oneMore);

        assertThat(failure(set(oneMore, 1))).isEqualTo(new CartFailure.CartFull(Cart.MAX_ITEMS));
        assertThat(cartService.getCart(binay).items()).hasSize(Cart.MAX_ITEMS);
    }

    @Test
    void setItemQuantityWhenTwoDevicesAddAtOnceShouldShareOneCart() throws Exception {
        List<ProductDetails> products = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            ProductDetails product = product("Product " + i, "10", 5);
            sell(product);
            products.add(product);
        }
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService devices = Executors.newFixedThreadPool(products.size());
        try {
            List<Future<Result<CartDetails, CartFailure>>> results = new ArrayList<>();
            for (ProductDetails product : products) {
                Callable<Result<CartDetails, CartFailure>> add = () -> {
                    start.await();
                    return set(product, 1);
                };
                results.add(devices.submit(add));
            }
            start.countDown();
            for (Future<Result<CartDetails, CartFailure>> result : results) {
                assertThat(result.get(30, TimeUnit.SECONDS).isSuccess()).isTrue();
            }
        } finally {
            devices.shutdownNow();
        }

        assertThat(cartService.getCart(binay).items()).extracting(CartItemDetails::productId)
                .containsExactlyInAnyOrderElementsOf(products.stream().map(ProductDetails::id).toList());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM cart.carts WHERE account_id = ?", Integer.class,
                binay.value())).isEqualTo(1);
    }

    private Result<CartDetails, CartFailure> set(ProductDetails product, int quantity) {
        return cartService.setItemQuantity(new SetItemQuantityCommand(binay, store, product.id(), quantity));
    }

    private void sell(ProductDetails product) {
        catalogProducts.put(product.id(), product);
    }

    private static ProductDetails withPrice(ProductDetails product, String price) {
        return new ProductDetails(product.id(), product.name(), product.brand(), product.description(),
                product.packSize(), product.categoryId(), product.mrp(), rupees(price), product.maxPerOrder(),
                product.createdAt());
    }

    private static CartDetails success(Result<CartDetails, CartFailure> result) {
        return result.fold(cart -> cart, failure -> {
            throw new AssertionError("Failed: " + failure);
        });
    }

    private static CartFailure failure(Result<CartDetails, CartFailure> result) {
        return result.fold(cart -> {
            throw new AssertionError("Did not fail: " + cart);
        }, failure -> failure);
    }
}