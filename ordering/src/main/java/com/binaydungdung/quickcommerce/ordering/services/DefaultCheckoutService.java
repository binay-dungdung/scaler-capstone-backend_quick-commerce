package com.binaydungdung.quickcommerce.ordering.services;

import com.binaydungdung.quickcommerce.cart.api.CartDetails;
import com.binaydungdung.quickcommerce.cart.api.CartItemDetails;
import com.binaydungdung.quickcommerce.cart.api.CartService;
import com.binaydungdung.quickcommerce.cart.api.ItemAvailability;
import com.binaydungdung.quickcommerce.catalog.api.ProductId;
import com.binaydungdung.quickcommerce.inventory.api.InventoryService;
import com.binaydungdung.quickcommerce.inventory.api.ReservationDetails;
import com.binaydungdung.quickcommerce.inventory.api.ReservationId;
import com.binaydungdung.quickcommerce.inventory.api.ReservationItem;
import com.binaydungdung.quickcommerce.inventory.api.ReserveStockCommand;
import com.binaydungdung.quickcommerce.inventory.api.ReserveStockFailure;
import com.binaydungdung.quickcommerce.ordering.api.CheckoutDetails;
import com.binaydungdung.quickcommerce.ordering.api.CheckoutFailure;
import com.binaydungdung.quickcommerce.ordering.api.CheckoutId;
import com.binaydungdung.quickcommerce.ordering.api.CheckoutItemDetails;
import com.binaydungdung.quickcommerce.ordering.api.CheckoutService;
import com.binaydungdung.quickcommerce.ordering.api.DeliveryEstimate;
import com.binaydungdung.quickcommerce.ordering.api.DeliveryEstimator;
import com.binaydungdung.quickcommerce.ordering.api.StartCheckoutCommand;
import com.binaydungdung.quickcommerce.ordering.configs.OrderingProperties;
import com.binaydungdung.quickcommerce.ordering.models.Address;
import com.binaydungdung.quickcommerce.ordering.models.Checkout;
import com.binaydungdung.quickcommerce.ordering.models.PricedItem;
import com.binaydungdung.quickcommerce.ordering.repositories.CheckoutRepository;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import com.binaydungdung.quickcommerce.storenetwork.api.ServiceabilityFailure;
import com.binaydungdung.quickcommerce.storenetwork.api.ServingStore;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreNetworkService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAspectSupport;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * A checkout runs in one transaction with the inventory's reservation, since both modules use the same database. When
 * any step fails after something was changed, the transaction is rolled back as a whole: the previous checkout stays
 * open and nothing new is held.
 */
@Service
@Transactional(readOnly = true)
public class DefaultCheckoutService implements CheckoutService {

    private static final Logger log = LoggerFactory.getLogger(DefaultCheckoutService.class);

    private final CheckoutRepository checkouts;
    private final StoreNetworkService stores;
    private final CartService carts;
    private final InventoryService inventory;
    private final ObjectProvider<DeliveryEstimator> estimator;
    private final Duration holdFor;
    private final Clock clock;

    public DefaultCheckoutService(CheckoutRepository checkouts, StoreNetworkService stores, CartService carts,
                                  InventoryService inventory, ObjectProvider<DeliveryEstimator> estimator,
                                  OrderingProperties properties, Clock clock) {
        this.checkouts = checkouts;
        this.stores = stores;
        this.carts = carts;
        this.inventory = inventory;
        this.estimator = estimator;
        this.holdFor = properties.checkoutHoldFor();
        this.clock = clock;
    }

    @Override
    @Transactional
    public Result<CheckoutDetails, CheckoutFailure> startCheckout(StartCheckoutCommand command) {
        Result<ServingStore, ServiceabilityFailure> serving =
                stores.findServingStore(command.deliveryAddress().location());
        if (serving instanceof Result.Failure<ServingStore, ServiceabilityFailure> failure) {
            return Result.failure(notServed(failure.reason()));
        }
        StoreId storeId = ((Result.Success<ServingStore, ServiceabilityFailure>) serving).value().storeId();

        CartDetails cart = carts.getCart(command.accountId());
        if (cart.items().isEmpty()) {
            return Result.failure(new CheckoutFailure.CartEmpty());
        }
        if (!storeId.equals(cart.storeId())) {
            return Result.failure(new CheckoutFailure.CartForAnotherStore(cart.storeId(), storeId));
        }
        List<ProductId> noLongerSold = cart.items().stream()
                .filter(item -> item.availability() == ItemAvailability.NO_LONGER_SOLD)
                .map(CartItemDetails::productId)
                .toList();
        if (!noLongerSold.isEmpty()) {
            return Result.failure(new CheckoutFailure.NoLongerSold(noLongerSold));
        }
        List<CheckoutFailure.ProductLimit> aboveLimit = cart.items().stream()
                .filter(item -> item.quantity() > item.maxPerOrder())
                .map(item -> new CheckoutFailure.ProductLimit(item.productId(), item.quantity(), item.maxPerOrder()))
                .toList();
        if (!aboveLimit.isEmpty()) {
            return Result.failure(new CheckoutFailure.AboveMaxPerOrder(aboveLimit));
        }

        DeliveryEstimator deliveryEstimator = estimator.getIfAvailable();
        DeliveryEstimate estimate = deliveryEstimator == null ? null
                : deliveryEstimator.estimate(storeId, command.deliveryAddress().location());
        if (estimate != null && estimate.storeBusy()) {
            return Result.failure(new CheckoutFailure.StoreBusy(storeId));
        }

        UUID accountId = command.accountId().value();
        Instant now = clock.instant();
        replaceOpenCheckout(accountId, now);

        Result<ReservationDetails, ReserveStockFailure> reserved = inventory.reserveStock(new ReserveStockCommand(
                storeId, cart.items().stream()
                        .map(item -> new ReservationItem(item.productId(), item.quantity()))
                        .toList(),
                holdFor));
        if (reserved instanceof Result.Failure<ReservationDetails, ReserveStockFailure> failure) {
            rollBack();
            return Result.failure(outOfStock(failure.reason()));
        }
        ReservationDetails reservation = ((Result.Success<ReservationDetails, ReserveStockFailure>) reserved).value();

        Checkout checkout = Checkout.open(accountId, storeId.value(), reservation.id().value(),
                cart.items().stream()
                        .map(item -> new PricedItem(item.productId().value(), item.name(), item.packSize(),
                                item.quantity(), item.price()))
                        .toList(),
                new Address(command.deliveryAddress()), now, reservation.expiresAt());
        try {
            checkouts.saveAndFlush(checkout);
        } catch (DataIntegrityViolationException anotherCheckoutWon) {
            rollBack();
            return Result.failure(new CheckoutFailure.CheckoutInProgress());
        }
        log.info("Checkout {} holds {} items at store {} until {}", checkout.getId(), checkout.getItems().size(),
                storeId.value(), checkout.getExpiresAt());
        return Result.success(details(checkout, cart, estimate));
    }

    /** Deletes up to {@code limit} checkouts created before the cutoff and returns how many it deleted. */
    @Transactional
    public int deleteCreatedBefore(Instant cutoff, int limit) {
        return checkouts.deleteCreatedBefore(cutoff, limit);
    }

    /**
     * Ends the customer's open checkout and gives its units back. Its hold may already have run out, or been ended by
     * the expiry job; then there is nothing to give back.
     */
    private void replaceOpenCheckout(UUID accountId, Instant now) {
        checkouts.lockOpenByAccountId(accountId).ifPresent(previous -> {
            previous.markReplaced(now);
            checkouts.flush();
            inventory.releaseReservation(new ReservationId(previous.getReservationId()));
            log.info("Checkout {} was replaced", previous.getId());
        });
    }

    /**
     * Marks the transaction for rollback here, in the method that started it. A failure that only the inventory
     * marked would make the commit throw instead of rolling back quietly.
     */
    private static void rollBack() {
        TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
    }

    private static CheckoutFailure notServed(ServiceabilityFailure failure) {
        if (failure instanceof ServiceabilityFailure.StoreClosed closed) {
            return new CheckoutFailure.StoreClosed(closed.opensAt());
        }
        return new CheckoutFailure.NotServiceable();
    }

    private static CheckoutFailure outOfStock(ReserveStockFailure failure) {
        ReserveStockFailure.NotEnoughStock notEnough = (ReserveStockFailure.NotEnoughStock) failure;
        return new CheckoutFailure.OutOfStock(notEnough.shortages().stream()
                .map(shortage -> new CheckoutFailure.Shortage(shortage.productId(), shortage.requested(),
                        shortage.available()))
                .toList());
    }

    private static CheckoutDetails details(Checkout checkout, CartDetails cart, DeliveryEstimate estimate) {
        List<CheckoutItemDetails> items = cart.items().stream()
                .map(item -> new CheckoutItemDetails(item.productId(), item.name(), item.packSize(), item.quantity(),
                        item.price(), item.lineTotal(), item.priceChanged()))
                .toList();
        return new CheckoutDetails(new CheckoutId(checkout.getId()), new StoreId(checkout.getStoreId()), items,
                checkout.total(), items.stream().anyMatch(CheckoutItemDetails::priceChanged),
                checkout.getAddress().toDeliveryAddress(), checkout.getExpiresAt(),
                estimate == null ? null : estimate.deliveryTime());
    }
}