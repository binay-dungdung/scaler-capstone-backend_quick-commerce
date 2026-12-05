package com.binaydungdung.quickcommerce.ordering.service;

import com.binaydungdung.quickcommerce.cart.api.CartService;
import com.binaydungdung.quickcommerce.catalog.api.Paging;
import com.binaydungdung.quickcommerce.catalog.api.ProductId;
import com.binaydungdung.quickcommerce.identity.api.AccountId;
import com.binaydungdung.quickcommerce.inventory.api.InventoryService;
import com.binaydungdung.quickcommerce.inventory.api.ReservationDetails;
import com.binaydungdung.quickcommerce.inventory.api.ReservationFailure;
import com.binaydungdung.quickcommerce.inventory.api.ReservationId;
import com.binaydungdung.quickcommerce.ordering.api.OrderChangeFailure;
import com.binaydungdung.quickcommerce.ordering.api.OrderDetails;
import com.binaydungdung.quickcommerce.ordering.api.OrderId;
import com.binaydungdung.quickcommerce.ordering.api.OrderItemDetails;
import com.binaydungdung.quickcommerce.ordering.api.OrderPage;
import com.binaydungdung.quickcommerce.ordering.api.OrderService;
import com.binaydungdung.quickcommerce.ordering.api.OrderStatus;
import com.binaydungdung.quickcommerce.ordering.api.OrderStatusChange;
import com.binaydungdung.quickcommerce.ordering.api.PlaceOrderCommand;
import com.binaydungdung.quickcommerce.ordering.api.PlaceOrderFailure;
import com.binaydungdung.quickcommerce.ordering.api.PlacedOrder;
import com.binaydungdung.quickcommerce.ordering.domain.Checkout;
import com.binaydungdung.quickcommerce.ordering.domain.CheckoutStatus;
import com.binaydungdung.quickcommerce.ordering.domain.Order;
import com.binaydungdung.quickcommerce.ordering.repository.CheckoutRepository;
import com.binaydungdung.quickcommerce.ordering.repository.OrderRepository;
import com.binaydungdung.quickcommerce.shareddomain.outcome.Result;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Slice;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Placing an order and every status change run in one transaction with the inventory change they cause, so an order
 * is never packed without its units leaving the store, or cancelled without them going back.
 */
@Service
@Transactional(readOnly = true)
public class DefaultOrderService implements OrderService {

    private static final Logger log = LoggerFactory.getLogger(DefaultOrderService.class);

    private final OrderRepository orders;
    private final CheckoutRepository checkouts;
    private final InventoryService inventory;
    private final CartService carts;
    private final Clock clock;

    public DefaultOrderService(OrderRepository orders, CheckoutRepository checkouts, InventoryService inventory,
                               CartService carts, Clock clock) {
        this.orders = orders;
        this.checkouts = checkouts;
        this.inventory = inventory;
        this.carts = carts;
        this.clock = clock;
    }

    /**
     * The checkout's row is locked first, so when the same request comes twice at once, the second waits, finds the
     * checkout ordered and answers with the first one's order.
     */
    @Override
    @Transactional
    public Result<PlacedOrder, PlaceOrderFailure> placeOrder(PlaceOrderCommand command) {
        UUID accountId = command.accountId().value();
        UUID checkoutId = command.checkoutId().value();
        Optional<Order> earlier = orders.findByCheckoutIdAndAccountId(checkoutId, accountId);
        if (earlier.isPresent()) {
            return Result.success(new PlacedOrder(details(earlier.get()), false));
        }
        Checkout checkout = checkouts.lockByIdAndAccountId(checkoutId, accountId).orElse(null);
        if (checkout == null) {
            return Result.failure(new PlaceOrderFailure.CheckoutNotFound(command.checkoutId()));
        }
        if (checkout.getStatus() == CheckoutStatus.ORDERED) {
            Order placed = orders.findByCheckoutIdAndAccountId(checkoutId, accountId).orElseThrow();
            return Result.success(new PlacedOrder(details(placed), false));
        }
        if (checkout.getStatus() == CheckoutStatus.REPLACED) {
            return Result.failure(new PlaceOrderFailure.CheckoutReplaced(command.checkoutId()));
        }
        Instant now = clock.instant();
        if (checkout.hasRunOut(now)) {
            return Result.failure(new PlaceOrderFailure.CheckoutExpired(command.checkoutId()));
        }
        Result<ReservationDetails, ReservationFailure> held =
                inventory.holdUntilPicked(new ReservationId(checkout.getReservationId()));
        if (held.isFailure()) {
            return Result.failure(new PlaceOrderFailure.CheckoutExpired(command.checkoutId()));
        }

        checkout = reread(checkout);
        checkout.markOrdered(now);
        Order order = Order.place(checkout, command.paymentMethod(), now);
        orders.save(order);
        carts.emptyCart(command.accountId());
        log.info("Order {} was placed from checkout {} at store {}", order.getId(), checkoutId, order.getStoreId());
        return Result.success(new PlacedOrder(details(order), true));
    }

    @Override
    public Optional<OrderDetails> findOrder(AccountId accountId, OrderId orderId) {
        return orders.findByIdAndAccountId(orderId.value(), accountId.value()).map(DefaultOrderService::details);
    }

    @Override
    public OrderPage listOrders(AccountId accountId, Paging paging) {
        return page(orders.findByAccountIdOrderByPlacedAtDescIdDesc(accountId.value(), pageable(paging)), paging);
    }

    @Override
    @Transactional
    public Result<OrderDetails, OrderChangeFailure> cancelOrder(AccountId accountId, OrderId orderId) {
        Order order = orders.lockById(orderId.value())
                .filter(found -> found.getAccountId().equals(accountId.value()))
                .orElse(null);
        if (order == null) {
            return Result.failure(new OrderChangeFailure.OrderNotFound(orderId));
        }
        if (order.getStatus() != OrderStatus.CONFIRMED && order.getStatus() != OrderStatus.CANCELLED) {
            return Result.failure(new OrderChangeFailure.NotAllowed(orderId, order.getStatus(), OrderStatus.CANCELLED));
        }
        return Result.success(moveTo(order, OrderStatus.CANCELLED));
    }

    @Override
    public OrderPage listStoreOrders(StoreId storeId, OrderStatus status, Paging paging) {
        return page(orders.findByStoreIdAndStatusOrderByPlacedAtAscIdAsc(storeId.value(), status, pageable(paging)),
                paging);
    }

    @Override
    @Transactional
    public Result<OrderDetails, OrderChangeFailure> changeStatus(OrderId orderId, OrderStatus status) {
        Order order = orders.lockById(orderId.value()).orElse(null);
        if (order == null) {
            return Result.failure(new OrderChangeFailure.OrderNotFound(orderId));
        }
        if (order.getStatus() != status && !order.canMoveTo(status)) {
            return Result.failure(new OrderChangeFailure.NotAllowed(orderId, order.getStatus(), status));
        }
        return Result.success(moveTo(order, status));
    }

    /**
     * Moves the locked order, with what the move means for its held units: packing takes them out of the store's
     * stock and cancelling gives them back. Moving to the status it has changes nothing. The order is read again after
     * the inventory change, for the reason given on {@link #reread}.
     */
    private OrderDetails moveTo(Order order, OrderStatus status) {
        if (order.getStatus() == status) {
            return details(order);
        }
        ReservationId reservationId = new ReservationId(order.getReservationId());
        if (status == OrderStatus.PACKED) {
            requireDone(inventory.markPicked(reservationId), order);
        } else if (status == OrderStatus.CANCELLED) {
            requireDone(inventory.releaseReservation(reservationId), order);
        }
        Order current = orders.findById(order.getId()).orElseThrow();
        OrderStatus from = current.getStatus();
        current.moveTo(status, clock.instant());
        log.info("Order {} moved from {} to {}", current.getId(), from, status);
        return details(current);
    }

    /**
     * The inventory's statements clear the persistence context after they run, which detaches every entity read
     * before them. The row lock stays until the transaction ends, so reading the checkout again gives the same row.
     */
    private Checkout reread(Checkout checkout) {
        return checkouts.findById(checkout.getId()).orElseThrow();
    }

    /** An order's units are held until it is packed or cancelled, so this can only fail through a bug. */
    private static void requireDone(Result<ReservationDetails, ReservationFailure> result, Order order) {
        if (result instanceof Result.Failure<ReservationDetails, ReservationFailure> failure) {
            throw new IllegalStateException("Reservation of order " + order.getId() + " failed: " + failure.reason());
        }
    }

    private static PageRequest pageable(Paging paging) {
        return PageRequest.of(paging.page(), paging.size());
    }

    private static OrderPage page(Slice<Order> slice, Paging paging) {
        return new OrderPage(slice.getContent().stream().map(DefaultOrderService::details).toList(), paging.page(),
                paging.size(), slice.hasNext());
    }

    private static OrderDetails details(Order order) {
        return new OrderDetails(new OrderId(order.getId()), new StoreId(order.getStoreId()), order.getStatus(),
                order.getItems().stream()
                        .map(item -> new OrderItemDetails(new ProductId(item.getProductId()), item.getProductName(),
                                item.getPackSize(), item.getQuantity(), item.getPrice(), item.lineTotal()))
                        .toList(),
                order.total(), order.getPaymentMethod(), order.getAddress().toDeliveryAddress(), order.getPlacedAt(),
                order.getHistory().stream()
                        .map(change -> new OrderStatusChange(change.getStatus(), change.getChangedAt()))
                        .toList());
    }
}