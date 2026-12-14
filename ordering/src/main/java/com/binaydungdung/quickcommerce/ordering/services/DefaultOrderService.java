package com.binaydungdung.quickcommerce.ordering.services;

import com.binaydungdung.quickcommerce.cart.api.CartService;
import com.binaydungdung.quickcommerce.catalog.api.Paging;
import com.binaydungdung.quickcommerce.catalog.api.ProductId;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.inventory.api.InventoryService;
import com.binaydungdung.quickcommerce.inventory.api.ReservationDetails;
import com.binaydungdung.quickcommerce.inventory.api.ReservationFailure;
import com.binaydungdung.quickcommerce.inventory.api.ReservationId;
import com.binaydungdung.quickcommerce.ordering.api.DeliveryEstimator;
import com.binaydungdung.quickcommerce.ordering.api.OrderChangeFailure;
import com.binaydungdung.quickcommerce.ordering.api.OrderDetails;
import com.binaydungdung.quickcommerce.ordering.api.OrderId;
import com.binaydungdung.quickcommerce.ordering.api.OrderItemDetails;
import com.binaydungdung.quickcommerce.ordering.api.OrderPage;
import com.binaydungdung.quickcommerce.ordering.api.OrderPaymentFailure;
import com.binaydungdung.quickcommerce.ordering.api.OrderService;
import com.binaydungdung.quickcommerce.ordering.api.OrderStatus;
import com.binaydungdung.quickcommerce.ordering.api.OrderStatusChange;
import com.binaydungdung.quickcommerce.ordering.api.OrderStatusListener;
import com.binaydungdung.quickcommerce.ordering.api.PaymentMethod;
import com.binaydungdung.quickcommerce.ordering.api.PlaceOrderCommand;
import com.binaydungdung.quickcommerce.ordering.api.PlaceOrderFailure;
import com.binaydungdung.quickcommerce.ordering.api.PlacedOrder;
import com.binaydungdung.quickcommerce.ordering.api.StatusChangeSource;
import com.binaydungdung.quickcommerce.ordering.models.Checkout;
import com.binaydungdung.quickcommerce.ordering.models.CheckoutStatus;
import com.binaydungdung.quickcommerce.ordering.models.Order;
import com.binaydungdung.quickcommerce.ordering.repositories.CheckoutRepository;
import com.binaydungdung.quickcommerce.ordering.repositories.OrderRepository;
import com.binaydungdung.quickcommerce.payment.api.CancelPaymentFailure;
import com.binaydungdung.quickcommerce.payment.api.PaymentDetails;
import com.binaydungdung.quickcommerce.payment.api.PaymentService;
import com.binaydungdung.quickcommerce.payment.api.RefundDetails;
import com.binaydungdung.quickcommerce.payment.api.RefundPaymentFailure;
import com.binaydungdung.quickcommerce.payment.api.StartPaymentCommand;
import com.binaydungdung.quickcommerce.payment.api.StartPaymentFailure;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Slice;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Placing an order and every status change run in one transaction with the inventory change they cause, so an order
 * is never packed without its units leaving the store, or cancelled without them going back. An online order is saved
 * in the same transaction as its payment, so no order ever waits for a payment that does not exist; the gateway is
 * called only after that transaction has committed, never inside one.
 *
 * <p>When an online order and its payment change together, the payment's row is locked first and the order's second:
 * the payment module locks the payment before it tells {@link OrderPaymentListener}, and cancelling an order cancels
 * its payment before it locks the order. Two transactions that lock the same rows in the same order wait for each
 * other instead of deadlocking. Refunding a cancelled order's payment locks no payment row, so it can run while the
 * order is locked.
 */
@Service
@Transactional(readOnly = true)
public class DefaultOrderService implements OrderService {

    private static final Logger log = LoggerFactory.getLogger(DefaultOrderService.class);

    /** The moves only the rider makes, once the order is packed. */
    private static final Set<OrderStatus> RIDER_MOVES = Set.of(OrderStatus.OUT_FOR_DELIVERY, OrderStatus.DELIVERED);

    private final OrderRepository orders;
    private final CheckoutRepository checkouts;
    private final InventoryService inventory;
    private final CartService carts;
    private final PaymentService payments;
    private final TransactionTemplate transactions;
    private final ObjectProvider<OrderStatusListener> statusListeners;
    private final ObjectProvider<DeliveryEstimator> estimator;
    private final Clock clock;

    public DefaultOrderService(OrderRepository orders, CheckoutRepository checkouts, InventoryService inventory,
                               CartService carts, PaymentService payments,
                               PlatformTransactionManager transactionManager,
                               ObjectProvider<OrderStatusListener> statusListeners,
                               ObjectProvider<DeliveryEstimator> estimator, Clock clock) {
        this.orders = orders;
        this.checkouts = checkouts;
        this.inventory = inventory;
        this.carts = carts;
        this.payments = payments;
        this.transactions = new TransactionTemplate(transactionManager);
        this.statusListeners = statusListeners;
        this.estimator = estimator;
        this.clock = clock;
    }

    /**
     * Two steps: save the order, with its payment when it is paid online, then open the payment's gateway order. A
     * gateway that cannot be reached does not undo the order: it waits for its payment, and placing it again tries
     * the gateways again, as does {@link #startPayment}. When nobody pays in time, the payment's expiry cancels it.
     */
    @Override
    @Transactional(propagation = Propagation.NEVER)
    public Result<PlacedOrder, PlaceOrderFailure> placeOrder(PlaceOrderCommand command) {
        Result<PlacedOrder, PlaceOrderFailure> placed = transactions.execute(status -> save(command));
        if (placed instanceof Result.Success<PlacedOrder, PlaceOrderFailure> success
                && success.value().order().status() == OrderStatus.PAYMENT_PENDING) {
            PlacedOrder order = success.value();
            OrderDetails withGatewayOrder = openGatewayOrder(order.order()).fold(opened -> opened,
                    failure -> order.order());
            return Result.success(new PlacedOrder(withGatewayOrder, order.newlyPlaced()));
        }
        return placed;
    }

    /**
     * The checkout's row is locked first, so when the same request comes twice at once, the second waits, finds the
     * checkout ordered and answers with the first one's order.
     */
    private Result<PlacedOrder, PlaceOrderFailure> save(PlaceOrderCommand command) {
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
        if (order.getStatus() == OrderStatus.CONFIRMED) {
            promise(order, now);
        }
        orders.save(order);
        PaymentDetails payment = order.isPaidOnline() ? payments.createPayment(paymentOf(order)) : null;
        carts.emptyCart(command.accountId());
        log.info("Order {} was placed from checkout {} at store {} as {}", order.getId(), checkoutId,
                order.getStoreId(), order.getStatus());
        OrderDetails placed = details(order, payment);
        statusListeners.orderedStream().forEach(listener -> listener.orderStatusChanged(placed));
        return Result.success(new PlacedOrder(placed, true));
    }

    @Override
    @Transactional(propagation = Propagation.NEVER)
    public Result<OrderDetails, OrderPaymentFailure> startPayment(AccountId accountId, OrderId orderId) {
        Optional<OrderDetails> found = transactions.execute(status -> findOrder(accountId, orderId));
        if (found.isEmpty()) {
            return Result.failure(new OrderPaymentFailure.OrderNotFound(orderId));
        }
        OrderDetails order = found.get();
        if (order.status() != OrderStatus.PAYMENT_PENDING) {
            return Result.failure(new OrderPaymentFailure.NotAwaitingPayment(orderId, order.status()));
        }
        return openGatewayOrder(order);
    }

    /**
     * Opens the gateway order of an order that waits for its payment, unless it has one. A payment whose time ran
     * out gets no gateway order: the customer could not finish paying before the expiry job ends it.
     */
    private Result<OrderDetails, OrderPaymentFailure> openGatewayOrder(OrderDetails order) {
        PaymentDetails payment = order.payment();
        if (payment.gatewayOrderId() != null) {
            return Result.success(order);
        }
        if (!clock.instant().isBefore(payment.expiresAt())) {
            return Result.failure(new OrderPaymentFailure.PaymentTimeRanOut(order.id()));
        }
        Result<PaymentDetails, StartPaymentFailure> started = payments.startPayment(
                new StartPaymentCommand(order.id().value(), payment.accountId(), payment.amount()));
        if (started instanceof Result.Success<PaymentDetails, StartPaymentFailure> success) {
            return Result.success(withPayment(order, success.value()));
        }
        log.warn("Order {} waits for its payment {}, whose gateway order could not be opened", order.id().value(),
                payment.id().value());
        return Result.failure(new OrderPaymentFailure.GatewayUnavailable(order.id()));
    }

    @Override
    public Optional<OrderDetails> findOrder(AccountId accountId, OrderId orderId) {
        return orders.findByIdAndAccountId(orderId.value(), accountId.value()).map(this::details);
    }

    @Override
    public Optional<OrderDetails> findOrder(OrderId orderId) {
        return orders.findById(orderId.value()).map(this::details);
    }

    @Override
    public OrderPage listOrders(AccountId accountId, Paging paging) {
        return page(orders.findByAccountIdOrderByPlacedAtDescIdDesc(accountId.value(), pageable(paging)), paging);
    }

    @Override
    @Transactional
    public Result<OrderDetails, OrderChangeFailure> cancelOrder(AccountId accountId, OrderId orderId) {
        Optional<PaymentMethod> paymentMethod = orders.findPaymentMethod(orderId.value(), accountId.value());
        if (paymentMethod.isEmpty()) {
            return Result.failure(new OrderChangeFailure.OrderNotFound(orderId));
        }
        if (paymentMethod.get() == PaymentMethod.ONLINE) {
            cancelUnpaidPayment(orderId);
        }
        Order order = orders.lockById(orderId.value()).orElseThrow();
        OrderStatus status = order.getStatus();
        if (status != OrderStatus.PAYMENT_PENDING && status != OrderStatus.CONFIRMED
                && status != OrderStatus.CANCELLED) {
            return Result.failure(new OrderChangeFailure.NotAllowed(orderId, status, OrderStatus.CANCELLED));
        }
        return Result.success(moveTo(order, OrderStatus.CANCELLED, StatusChangeSource.CUSTOMER, accountId));
    }

    /**
     * Cancels the payment while it is unpaid, before the order is locked. A payment the gateway captured first stays
     * paid, and by then its order is CONFIRMED; cancelling that order refunds it.
     */
    private void cancelUnpaidPayment(OrderId orderId) {
        Result<PaymentDetails, CancelPaymentFailure> cancelled = payments.cancelPayment(orderId.value());
        if (cancelled instanceof Result.Failure<PaymentDetails, CancelPaymentFailure> failure
                && failure.reason() instanceof CancelPaymentFailure.PaymentNotFound) {
            throw new IllegalStateException("Online order " + orderId.value() + " has no payment");
        }
    }

    @Override
    public Optional<AccountId> findCustomer(OrderId orderId) {
        return orders.findAccountId(orderId.value()).map(AccountId::new);
    }

    @Override
    public Optional<StoreId> findOrderStore(OrderId orderId) {
        return orders.findStoreId(orderId.value()).map(StoreId::new);
    }

    @Override
    public long countOpenOrders(StoreId storeId) {
        return orders.countOpenOrders(storeId.value());
    }

    @Override
    public OrderPage listStoreOrders(StoreId storeId, OrderStatus status, Paging paging) {
        return page(orders.findByStoreIdAndStatusOrderByPlacedAtAscIdAsc(storeId.value(), status, pageable(paging)),
                paging);
    }

    @Override
    @Transactional
    public Result<OrderDetails, OrderChangeFailure> changeStatus(OrderId orderId, OrderStatus status,
                                                                 AccountId changedBy) {
        Order order = orders.lockById(orderId.value()).orElse(null);
        if (order == null) {
            return Result.failure(new OrderChangeFailure.OrderNotFound(orderId));
        }
        if (order.getStatus() != status && (order.getStatus() == OrderStatus.PAYMENT_PENDING
                || RIDER_MOVES.contains(status) || !order.canMoveTo(status))) {
            return Result.failure(new OrderChangeFailure.NotAllowed(orderId, order.getStatus(), status));
        }
        return Result.success(moveTo(order, status, StatusChangeSource.STORE, changedBy));
    }

    @Override
    @Transactional
    public Result<OrderDetails, OrderChangeFailure> changeStatusForRider(OrderId orderId, OrderStatus status,
                                                                         AccountId riderId) {
        Order order = orders.lockById(orderId.value()).orElse(null);
        if (order == null) {
            return Result.failure(new OrderChangeFailure.OrderNotFound(orderId));
        }
        if (order.getStatus() != status && (!RIDER_MOVES.contains(status) || !order.canMoveTo(status))) {
            return Result.failure(new OrderChangeFailure.NotAllowed(orderId, order.getStatus(), status));
        }
        return Result.success(moveTo(order, status, StatusChangeSource.RIDER, riderId));
    }

    /**
     * The gateway captured the order's payment; runs in the payment module's transaction. A payment whose order no
     * longer waits for it changes nothing here and is logged for someone to look at.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void confirmPaid(PaymentDetails payment) {
        Order order = lockForPayment(payment);
        if (order == null) {
            return;
        }
        if (order.getStatus() != OrderStatus.PAYMENT_PENDING) {
            log.error("Payment {} was paid, but its order {} is {}", payment.id().value(), order.getId(),
                    order.getStatus());
            return;
        }
        promise(order, clock.instant());
        moveTo(order, OrderStatus.CONFIRMED, StatusChangeSource.PAYMENT, null);
    }

    /**
     * Promises the order by now plus the store's estimate, read before the order counts as open, so the estimate
     * counts only the orders ahead of it. Without an estimator the order has no promise.
     */
    private void promise(Order order, Instant now) {
        DeliveryEstimator deliveryEstimator = estimator.getIfAvailable();
        if (deliveryEstimator != null) {
            order.promiseBy(now.plus(deliveryEstimator.estimate(new StoreId(order.getStoreId()),
                    order.getAddress().toDeliveryAddress().location()).deliveryTime()));
        }
    }

    /**
     * Nobody paid the order in time; runs in the payment module's transaction. The order is cancelled and its held
     * units go back to the store.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void cancelUnpaid(PaymentDetails payment) {
        Order order = lockForPayment(payment);
        if (order == null || order.getStatus() == OrderStatus.CANCELLED) {
            return;
        }
        if (order.getStatus() != OrderStatus.PAYMENT_PENDING) {
            log.error("Payment {} expired, but its order {} is {}", payment.id().value(), order.getId(),
                    order.getStatus());
            return;
        }
        moveTo(order, OrderStatus.CANCELLED, StatusChangeSource.PAYMENT, null);
    }

    /** The payment's order, locked, or null when there is no such order. */
    private Order lockForPayment(PaymentDetails payment) {
        Order order = orders.lockById(payment.orderId()).orElse(null);
        if (order == null) {
            log.warn("Payment {} is for order {}, which does not exist", payment.id().value(), payment.orderId());
        }
        return order;
    }

    /**
     * Moves the locked order, with what the move means for its held units: packing takes them out of the store's
     * stock and cancelling gives them back. Cancelling a paid online order also refunds its payment. Every
     * {@link OrderStatusListener} is told after the move, in the same transaction. Moving to the status it has changes
     * nothing, adds no row to its history and tells no listener. The order is read again after the inventory
     * change, for the reason given on {@link #reread}. changedBy is null when the payment makes the change.
     */
    private OrderDetails moveTo(Order order, OrderStatus status, StatusChangeSource source, AccountId changedBy) {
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
        current.moveTo(status, clock.instant(), source, changedBy == null ? null : changedBy.value());
        log.info("Order {} moved from {} to {} by {}", current.getId(), from, status, source);
        if (status == OrderStatus.CANCELLED && current.isPaidOnline()) {
            refundIfPaid(current);
        }
        OrderDetails moved = details(current);
        statusListeners.orderedStream().forEach(listener -> listener.orderStatusChanged(moved));
        return moved;
    }

    /**
     * Saves the refund of a cancelled order's payment in the cancel's transaction, so the order is never cancelled
     * without its money going back. A payment that was never paid has nothing to give back; one the gateway captured
     * after it ended is refunded by the payment module on its own.
     */
    private void refundIfPaid(Order order) {
        Result<RefundDetails, RefundPaymentFailure> refund = payments.refundPayment(order.getId());
        if (refund instanceof Result.Failure<RefundDetails, RefundPaymentFailure> failure
                && failure.reason() instanceof RefundPaymentFailure.PaymentNotFound) {
            throw new IllegalStateException("Online order " + order.getId() + " has no payment");
        }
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

    private static StartPaymentCommand paymentOf(Order order) {
        return new StartPaymentCommand(order.getId(), new AccountId(order.getAccountId()), order.total());
    }

    private static PageRequest pageable(Paging paging) {
        return PageRequest.of(paging.page(), paging.size());
    }

    /** The payments of the page's online orders are read in one query, not one per order. */
    private OrderPage page(Slice<Order> slice, Paging paging) {
        List<UUID> paidOnline = slice.getContent().stream().filter(Order::isPaidOnline).map(Order::getId).toList();
        Map<UUID, PaymentDetails> paymentsByOrder = payments.findByOrderIds(paidOnline).stream()
                .collect(Collectors.toMap(PaymentDetails::orderId, Function.identity()));
        return new OrderPage(slice.getContent().stream()
                .map(order -> details(order, paymentsByOrder.get(order.getId())))
                .toList(), paging.page(), paging.size(), slice.hasNext());
    }

    private OrderDetails details(Order order) {
        PaymentDetails payment = order.isPaidOnline()
                ? payments.findByOrderId(order.getId()).orElseThrow(() ->
                        new IllegalStateException("Online order " + order.getId() + " has no payment"))
                : null;
        return details(order, payment);
    }

    private static OrderDetails details(Order order, PaymentDetails payment) {
        return new OrderDetails(new OrderId(order.getId()), new StoreId(order.getStoreId()), order.getStatus(),
                order.getItems().stream()
                        .map(item -> new OrderItemDetails(new ProductId(item.getProductId()), item.getProductName(),
                                item.getPackSize(), item.getQuantity(), item.getPrice(), item.lineTotal()))
                        .toList(),
                order.total(), order.getPaymentMethod(), order.getAddress().toDeliveryAddress(), order.getPlacedAt(),
                order.getPromisedBy(),
                order.getHistory().stream()
                        .map(change -> new OrderStatusChange(change.getStatus(), change.getChangedAt(),
                                change.getSource(),
                                change.getChangedBy() == null ? null : new AccountId(change.getChangedBy())))
                        .toList(),
                payment);
    }

    private static OrderDetails withPayment(OrderDetails order, PaymentDetails payment) {
        return new OrderDetails(order.id(), order.storeId(), order.status(), order.items(), order.total(),
                order.paymentMethod(), order.deliveryAddress(), order.placedAt(), order.promisedBy(), order.history(),
                payment);
    }
}
