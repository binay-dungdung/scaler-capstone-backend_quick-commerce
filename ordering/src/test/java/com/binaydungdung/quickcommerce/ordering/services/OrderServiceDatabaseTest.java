package com.binaydungdung.quickcommerce.ordering.services;

import com.binaydungdung.quickcommerce.cart.api.CartDetails;
import com.binaydungdung.quickcommerce.cart.api.CartItemDetails;
import com.binaydungdung.quickcommerce.cart.api.CartService;
import com.binaydungdung.quickcommerce.catalog.api.Paging;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.inventory.api.InventoryService;
import com.binaydungdung.quickcommerce.inventory.api.ReservationDetails;
import com.binaydungdung.quickcommerce.inventory.api.ReservationFailure;
import com.binaydungdung.quickcommerce.inventory.api.ReservationId;
import com.binaydungdung.quickcommerce.inventory.api.ReservationStatus;
import com.binaydungdung.quickcommerce.inventory.api.ReserveStockCommand;
import com.binaydungdung.quickcommerce.ordering.api.CheckoutDetails;
import com.binaydungdung.quickcommerce.ordering.api.CheckoutFailure;
import com.binaydungdung.quickcommerce.ordering.api.CheckoutId;
import com.binaydungdung.quickcommerce.ordering.api.CheckoutService;
import com.binaydungdung.quickcommerce.ordering.api.DeliveryEstimate;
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
import com.binaydungdung.quickcommerce.ordering.api.StartCheckoutCommand;
import com.binaydungdung.quickcommerce.ordering.api.StatusChangeSource;
import com.binaydungdung.quickcommerce.ordering.configs.OrderingConfiguration;
import com.binaydungdung.quickcommerce.payment.api.PaymentDetails;
import com.binaydungdung.quickcommerce.payment.api.PaymentId;
import com.binaydungdung.quickcommerce.payment.api.PaymentStatus;
import com.binaydungdung.quickcommerce.payment.api.RefundReason;
import com.binaydungdung.quickcommerce.payment.api.RefundStatus;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import com.binaydungdung.quickcommerce.shared.testing.MovableClock;
import com.binaydungdung.quickcommerce.shared.testing.TestPostgres;
import com.binaydungdung.quickcommerce.storenetwork.api.ServingStore;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreNetworkService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static com.binaydungdung.quickcommerce.ordering.TestOrdering.HOME;
import static com.binaydungdung.quickcommerce.ordering.TestOrdering.NOW;
import static com.binaydungdung.quickcommerce.ordering.TestOrdering.cartItem;
import static com.binaydungdung.quickcommerce.ordering.TestOrdering.newAccountId;
import static com.binaydungdung.quickcommerce.ordering.TestOrdering.newStoreId;
import static com.binaydungdung.quickcommerce.ordering.TestOrdering.rupees;
import static com.binaydungdung.quickcommerce.ordering.services.CheckoutServiceDatabaseTest.success;
import static com.binaydungdung.quickcommerce.ordering.services.FakePaymentService.PAY_WITHIN;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Both service beans and the payment listener on a real database, with the store, cart and inventory modules replaced
 * by mocks and the payment module by {@link FakePaymentService}. Checkouts are made through the checkout service, as a
 * customer would make them. The payment module calls the listener inside its own transaction, so a test does too.
 * Every test uses a new account and a new store.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({DefaultCheckoutService.class, DefaultOrderService.class, OrderPaymentListener.class,
        OrderingConfiguration.class})
class OrderServiceDatabaseTest {

    private final AccountId binay = newAccountId();
    private final AccountId staff = newAccountId();
    private final StoreId store = newStoreId();
    private final CartItemDetails milk = cartItem("Toned Milk", 2, "27");
    private final CartItemDetails bread = cartItem("Brown Bread", 1, "45");

    @MockitoBean
    private StoreNetworkService stores;
    @MockitoBean
    private CartService carts;
    @MockitoBean
    private InventoryService inventory;
    @MockitoBean
    private OrderStatusListener statusListener;
    @MockitoBean
    private DeliveryEstimator estimator;
    @Autowired
    private CheckoutService checkoutService;
    @Autowired
    private OrderService orderService;
    @Autowired
    private OrderPaymentListener paymentListener;
    @Autowired
    private FakePaymentService payments;
    @Autowired
    private MovableClock clock;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PlatformTransactionManager transactionManager;

    @TestConfiguration
    static class Payments {

        @Bean
        FakePaymentService fakePaymentService(MovableClock clock) {
            return new FakePaymentService(clock);
        }
    }

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        TestPostgres.register(registry, "ordering");
    }

    @BeforeEach
    void setUp() {
        clock.moveTo(NOW);
        payments.takeGatewayDown(false);
        when(estimator.estimate(any(), any())).thenReturn(new DeliveryEstimate(Duration.ofMinutes(15), false));
        when(stores.findServingStore(any())).thenReturn(Result.success(new ServingStore(store, "Indiranagar", 900)));
        when(carts.getCart(any())).thenAnswer(call -> new CartDetails(store, List.of(milk, bread), rupees("99"),
                false, false));
        when(inventory.reserveStock(any())).thenAnswer(call -> {
            ReserveStockCommand command = call.getArgument(0);
            Instant now = clock.instant();
            return Result.success(new ReservationDetails(new ReservationId(UUID.randomUUID()), command.storeId(),
                    command.items(), ReservationStatus.ACTIVE, now, now.plus(command.holdFor()), null));
        });
        when(inventory.holdUntilPicked(any())).thenAnswer(call -> ended(call.getArgument(0), ReservationStatus.ACTIVE));
        when(inventory.markPicked(any())).thenAnswer(call -> ended(call.getArgument(0), ReservationStatus.PICKED));
        when(inventory.releaseReservation(any()))
                .thenAnswer(call -> ended(call.getArgument(0), ReservationStatus.RELEASED));
    }

    @Test
    void placeOrderShouldConfirmKeepUnitsHeldAndEmptyCart() {
        CheckoutDetails checkout = checkout(binay);
        clock.moveBy(Duration.ofMinutes(2));

        PlacedOrder placed = placed(orderService.placeOrder(place(binay, checkout.id())));

        OrderDetails order = placed.order();
        assertThat(placed.newlyPlaced()).isTrue();
        assertThat(order.status()).isEqualTo(OrderStatus.CONFIRMED);
        assertThat(order.storeId()).isEqualTo(store);
        assertThat(order.items()).containsExactly(
                new OrderItemDetails(milk.productId(), "Toned Milk", "500 ml", 2, rupees("27"), rupees("54")),
                new OrderItemDetails(bread.productId(), "Brown Bread", "500 ml", 1, rupees("45"), rupees("45")));
        assertThat(order.total()).isEqualTo(rupees("99"));
        assertThat(order.paymentMethod()).isEqualTo(PaymentMethod.CASH_ON_DELIVERY);
        assertThat(order.deliveryAddress()).isEqualTo(HOME);
        assertThat(order.placedAt()).isEqualTo(NOW.plus(Duration.ofMinutes(2)));
        assertThat(order.promisedBy()).isEqualTo(order.placedAt().plus(Duration.ofMinutes(15)));
        assertThat(order.history()).containsExactly(new OrderStatusChange(OrderStatus.CONFIRMED, order.placedAt(),
                StatusChangeSource.CUSTOMER, binay));
        verify(inventory).holdUntilPicked(reservationOf(checkout));
        verify(carts).emptyCart(binay);
        assertThat(jdbc.queryForObject("SELECT status FROM ordering.checkouts WHERE id = ?", String.class,
                checkout.id().value())).isEqualTo("ORDERED");
        assertThat(orderService.findOrder(binay, order.id())).contains(order);
    }

    @Test
    void startCheckoutShouldShowDeliveryTimeAndWhenStoreBusyShouldRefuse() {
        CheckoutDetails checkout = checkout(binay);
        when(estimator.estimate(store, HOME.location())).thenReturn(new DeliveryEstimate(Duration.ofMinutes(40), true));

        assertThat(checkout.estimatedDeliveryTime()).isEqualTo(Duration.ofMinutes(15));
        assertThat(failure(checkoutService.startCheckout(new StartCheckoutCommand(binay, HOME))))
                .isEqualTo(new CheckoutFailure.StoreBusy(store));
        assertThat(jdbc.queryForObject("SELECT status FROM ordering.checkouts WHERE id = ?", String.class,
                checkout.id().value())).isEqualTo("OPEN");
        verify(inventory, times(1)).reserveStock(any());
    }

    @Test
    void countOpenOrdersShouldCountOrdersStillToPackOrHandOver() {
        placed(orderService.placeOrder(place(binay, checkout(binay).id())));
        AccountId someoneElse = newAccountId();
        OrderId packed = placed(orderService.placeOrder(place(someoneElse, checkout(someoneElse).id()))).order().id();
        AccountId third = newAccountId();
        OrderId cancelled = placed(orderService.placeOrder(place(third, checkout(third).id()))).order().id();
        AccountId fourth = newAccountId();
        placed(orderService.placeOrder(placeOnline(fourth, checkout(fourth).id())));

        changed(orderService.changeStatus(packed, OrderStatus.PICKING, staff));
        changed(orderService.changeStatus(packed, OrderStatus.PACKED, staff));
        changed(orderService.cancelOrder(third, cancelled));

        assertThat(orderService.countOpenOrders(store)).isEqualTo(2);
        assertThat(orderService.countOpenOrders(newStoreId())).isZero();
    }

    @Test
    void placeOrderWhenSameCheckoutAgainShouldReturnSameOrder() {
        CheckoutDetails checkout = checkout(binay);
        OrderDetails first = placed(orderService.placeOrder(place(binay, checkout.id()))).order();

        PlacedOrder again = placed(orderService.placeOrder(place(binay, checkout.id())));

        assertThat(again.newlyPlaced()).isFalse();
        assertThat(again.order()).isEqualTo(first);
        verify(inventory, times(1)).holdUntilPicked(any());
        assertThat(ordersOf(binay)).isEqualTo(1);
    }

    @Test
    void placeOrderWhenSameCheckoutAtOnceShouldMakeOneOrder() throws Exception {
        CheckoutDetails checkout = checkout(binay);
        int requests = 4;
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(requests);
        List<Future<Result<PlacedOrder, PlaceOrderFailure>>> results = new ArrayList<>();
        List<PlacedOrder> placed = new ArrayList<>();
        try {
            for (int i = 0; i < requests; i++) {
                Callable<Result<PlacedOrder, PlaceOrderFailure>> place = () -> {
                    start.await();
                    return orderService.placeOrder(place(binay, checkout.id()));
                };
                results.add(pool.submit(place));
            }
            start.countDown();
            for (Future<Result<PlacedOrder, PlaceOrderFailure>> result : results) {
                placed.add(placed(result.get(30, TimeUnit.SECONDS)));
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(placed).filteredOn(PlacedOrder::newlyPlaced).hasSize(1);
        assertThat(placed).extracting(order -> order.order().id()).containsOnly(placed.get(0).order().id());
        assertThat(ordersOf(binay)).isEqualTo(1);
    }

    @Test
    void placeOrderWhenCheckoutBelongsToAnotherCustomerShouldReturnNotFound() {
        CheckoutDetails checkout = checkout(binay);
        CheckoutId unknown = new CheckoutId(UUID.randomUUID());

        assertThat(failure(orderService.placeOrder(place(newAccountId(), checkout.id()))))
                .isEqualTo(new PlaceOrderFailure.CheckoutNotFound(checkout.id()));
        assertThat(failure(orderService.placeOrder(place(binay, unknown))))
                .isEqualTo(new PlaceOrderFailure.CheckoutNotFound(unknown));
    }

    @Test
    void placeOrderWhenHoldRanOutShouldRefuse() {
        CheckoutDetails runOut = checkout(binay);
        clock.moveTo(runOut.expiresAt());

        assertThat(failure(orderService.placeOrder(place(binay, runOut.id()))))
                .isEqualTo(new PlaceOrderFailure.CheckoutExpired(runOut.id()));
        verify(inventory, never()).holdUntilPicked(any());

        CheckoutDetails endedInInventory = checkout(binay);
        when(inventory.holdUntilPicked(any())).thenAnswer(call ->
                Result.failure(new ReservationFailure.HoldRanOut(call.getArgument(0))));
        assertThat(failure(orderService.placeOrder(place(binay, endedInInventory.id()))))
                .isEqualTo(new PlaceOrderFailure.CheckoutExpired(endedInInventory.id()));
        assertThat(ordersOf(binay)).isZero();
    }

    @Test
    void placeOrderWhenCheckoutReplacedShouldRefuse() {
        CheckoutDetails replaced = checkout(binay);
        checkout(binay);

        assertThat(failure(orderService.placeOrder(place(binay, replaced.id()))))
                .isEqualTo(new PlaceOrderFailure.CheckoutReplaced(replaced.id()));
    }

    @Test
    void cancelOrderWhenBeforePickingShouldCancelAndReturnUnits() {
        CheckoutDetails checkout = checkout(binay);
        OrderDetails order = placed(orderService.placeOrder(place(binay, checkout.id()))).order();
        clock.moveBy(Duration.ofMinutes(1));

        OrderDetails cancelled = changed(orderService.cancelOrder(binay, order.id()));

        assertThat(cancelled.status()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(cancelled.history()).extracting(OrderStatusChange::status)
                .containsExactly(OrderStatus.CONFIRMED, OrderStatus.CANCELLED);
        assertThat(changed(orderService.cancelOrder(binay, order.id()))).isEqualTo(cancelled);
        verify(inventory, times(1)).releaseReservation(reservationOf(checkout));
    }

    @Test
    void cancelOrderWhenPickingStartedOrOtherCustomersShouldRefuse() {
        OrderDetails order = placed(orderService.placeOrder(place(binay, checkout(binay).id()))).order();

        assertThat(failure(orderService.cancelOrder(newAccountId(), order.id())))
                .isEqualTo(new OrderChangeFailure.OrderNotFound(order.id()));
        changed(orderService.changeStatus(order.id(), OrderStatus.PICKING, staff));
        assertThat(failure(orderService.cancelOrder(binay, order.id())))
                .isEqualTo(new OrderChangeFailure.NotAllowed(order.id(), OrderStatus.PICKING, OrderStatus.CANCELLED));
        verify(inventory, never()).releaseReservation(any());
    }

    @Test
    void changeStatusAndChangeStatusForRiderShouldPackAndDeliverOrder() {
        CheckoutDetails checkout = checkout(binay);
        OrderId orderId = placed(orderService.placeOrder(place(binay, checkout.id()))).order().id();
        AccountId rider = AccountId.newId();

        changed(orderService.changeStatus(orderId, OrderStatus.PICKING, staff));
        verify(inventory, never()).markPicked(any());
        changed(orderService.changeStatus(orderId, OrderStatus.PACKED, staff));
        changed(orderService.changeStatus(orderId, OrderStatus.PACKED, staff));
        verify(inventory, times(1)).markPicked(reservationOf(checkout));
        assertThat(failure(orderService.changeStatus(orderId, OrderStatus.OUT_FOR_DELIVERY, staff)))
                .isEqualTo(new OrderChangeFailure.NotAllowed(orderId, OrderStatus.PACKED,
                        OrderStatus.OUT_FOR_DELIVERY));
        assertThat(failure(orderService.changeStatusForRider(orderId, OrderStatus.DELIVERED, rider)))
                .isEqualTo(new OrderChangeFailure.NotAllowed(orderId, OrderStatus.PACKED, OrderStatus.DELIVERED));
        changed(orderService.changeStatusForRider(orderId, OrderStatus.OUT_FOR_DELIVERY, rider));
        changed(orderService.changeStatusForRider(orderId, OrderStatus.OUT_FOR_DELIVERY, rider));
        assertThat(failure(orderService.changeStatus(orderId, OrderStatus.DELIVERED, staff)))
                .isEqualTo(new OrderChangeFailure.NotAllowed(orderId, OrderStatus.OUT_FOR_DELIVERY,
                        OrderStatus.DELIVERED));
        OrderDetails delivered = changed(orderService.changeStatusForRider(orderId, OrderStatus.DELIVERED, rider));

        assertThat(delivered.history())
                .extracting(OrderStatusChange::status, OrderStatusChange::source, OrderStatusChange::changedBy)
                .containsExactly(tuple(OrderStatus.CONFIRMED, StatusChangeSource.CUSTOMER, binay),
                        tuple(OrderStatus.PICKING, StatusChangeSource.STORE, staff),
                        tuple(OrderStatus.PACKED, StatusChangeSource.STORE, staff),
                        tuple(OrderStatus.OUT_FOR_DELIVERY, StatusChangeSource.RIDER, rider),
                        tuple(OrderStatus.DELIVERED, StatusChangeSource.RIDER, rider));
        assertThat(orderService.findOrder(binay, orderId)).contains(delivered);
        assertThat(orderService.findOrder(orderId)).contains(delivered);
        OrderId unknown = new OrderId(UUID.randomUUID());
        assertThat(failure(orderService.changeStatus(unknown, OrderStatus.PICKING, staff)))
                .isEqualTo(new OrderChangeFailure.OrderNotFound(unknown));
        assertThat(failure(orderService.changeStatusForRider(unknown, OrderStatus.DELIVERED, rider)))
                .isEqualTo(new OrderChangeFailure.OrderNotFound(unknown));
        assertThat(orderService.findOrder(unknown)).isEmpty();
        assertThat(orderService.findCustomer(orderId)).contains(binay);
        assertThat(orderService.findCustomer(unknown)).isEmpty();
    }

    @Test
    void changeStatusShouldTellListenersOfEveryRealMove() {
        CheckoutDetails checkout = checkout(binay);
        OrderDetails placed = placed(orderService.placeOrder(place(binay, checkout.id()))).order();
        placed(orderService.placeOrder(place(binay, checkout.id())));
        OrderId orderId = placed.id();

        changed(orderService.changeStatus(orderId, OrderStatus.PICKING, staff));
        changed(orderService.changeStatus(orderId, OrderStatus.PICKING, staff));
        OrderDetails packed = changed(orderService.changeStatus(orderId, OrderStatus.PACKED, staff));

        ArgumentCaptor<OrderDetails> told = ArgumentCaptor.forClass(OrderDetails.class);
        verify(statusListener, times(3)).orderStatusChanged(told.capture());
        assertThat(told.getAllValues()).extracting(OrderDetails::status)
                .containsExactly(OrderStatus.CONFIRMED, OrderStatus.PICKING, OrderStatus.PACKED);
        assertThat(told.getAllValues().get(0)).isEqualTo(placed);
        assertThat(told.getAllValues().get(2)).isEqualTo(packed);
    }

    @Test
    void placeOrderWhenOnlineShouldTellListenersAtPlacingAndConfirming() {
        OrderDetails order = placed(orderService.placeOrder(placeOnline(binay, checkout(binay).id()))).order();
        PaymentDetails paid = payments.pay(order.id().value());
        inTransaction(() -> paymentListener.paymentPaid(paid));

        ArgumentCaptor<OrderDetails> told = ArgumentCaptor.forClass(OrderDetails.class);
        verify(statusListener, times(2)).orderStatusChanged(told.capture());
        assertThat(told.getAllValues()).extracting(OrderDetails::status)
                .containsExactly(OrderStatus.PAYMENT_PENDING, OrderStatus.CONFIRMED);
    }

    @Test
    void changeStatusForRiderWhenNotPackedShouldRefuse() {
        OrderId orderId = placed(orderService.placeOrder(place(binay, checkout(binay).id()))).order().id();
        AccountId rider = AccountId.newId();

        assertThat(failure(orderService.changeStatusForRider(orderId, OrderStatus.OUT_FOR_DELIVERY, rider)))
                .isEqualTo(new OrderChangeFailure.NotAllowed(orderId, OrderStatus.CONFIRMED,
                        OrderStatus.OUT_FOR_DELIVERY));
        assertThat(failure(orderService.changeStatusForRider(orderId, OrderStatus.CANCELLED, rider)))
                .isEqualTo(new OrderChangeFailure.NotAllowed(orderId, OrderStatus.CONFIRMED, OrderStatus.CANCELLED));
        assertThat(failure(orderService.changeStatusForRider(orderId, OrderStatus.PICKING, rider)))
                .isEqualTo(new OrderChangeFailure.NotAllowed(orderId, OrderStatus.CONFIRMED, OrderStatus.PICKING));
    }

    @Test
    void findOrderWhenChangeHasNoSourceShouldShowNoSource() {
        OrderId orderId = placed(orderService.placeOrder(place(binay, checkout(binay).id()))).order().id();
        jdbc.update("UPDATE ordering.order_status_changes SET source = NULL, changed_by = NULL WHERE order_id = ?",
                orderId.value());

        assertThat(orderService.findOrder(binay, orderId).orElseThrow().history())
                .containsExactly(new OrderStatusChange(OrderStatus.CONFIRMED, NOW, null, null));
    }

    @Test
    void changeStatusWhenStoreCancelsWhilePickingShouldReturnUnits() {
        CheckoutDetails checkout = checkout(binay);
        OrderId orderId = placed(orderService.placeOrder(place(binay, checkout.id()))).order().id();
        changed(orderService.changeStatus(orderId, OrderStatus.PICKING, staff));

        assertThat(changed(orderService.changeStatus(orderId, OrderStatus.CANCELLED, staff)).status())
                .isEqualTo(OrderStatus.CANCELLED);
        verify(inventory).releaseReservation(reservationOf(checkout));
        verify(inventory, never()).markPicked(any());
    }

    @Test
    void listOrdersShouldReturnOnlyOwnOrdersNewestFirst() {
        List<OrderId> placedInOrder = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            placedInOrder.add(placed(orderService.placeOrder(place(binay, checkout(binay).id()))).order().id());
            clock.moveBy(Duration.ofMinutes(1));
        }
        AccountId someoneElse = newAccountId();
        placed(orderService.placeOrder(place(someoneElse, checkout(someoneElse).id())));

        OrderPage first = orderService.listOrders(binay, new Paging(0, 2));
        OrderPage second = orderService.listOrders(binay, new Paging(1, 2));

        assertThat(first.orders()).extracting(OrderDetails::id)
                .containsExactly(placedInOrder.get(2), placedInOrder.get(1));
        assertThat(first.orders().get(0).items()).hasSize(2);
        assertThat(first.hasMore()).isTrue();
        assertThat(second.orders()).extracting(OrderDetails::id).containsExactly(placedInOrder.get(0));
        assertThat(second.hasMore()).isFalse();
        assertThat(orderService.findOrder(someoneElse, placedInOrder.get(0))).isEmpty();
    }

    @Test
    void listStoreOrdersShouldReturnOneStatusOldestFirst() {
        OrderId older = placed(orderService.placeOrder(place(binay, checkout(binay).id()))).order().id();
        clock.moveBy(Duration.ofMinutes(1));
        AccountId someoneElse = newAccountId();
        OrderId newer = placed(orderService.placeOrder(place(someoneElse, checkout(someoneElse).id()))).order().id();
        clock.moveBy(Duration.ofMinutes(1));
        AccountId third = newAccountId();
        OrderId picking = placed(orderService.placeOrder(place(third, checkout(third).id()))).order().id();
        changed(orderService.changeStatus(picking, OrderStatus.PICKING, staff));

        OrderPage confirmed = orderService.listStoreOrders(store, OrderStatus.CONFIRMED, new Paging(0, 20));

        assertThat(confirmed.orders()).extracting(OrderDetails::id).containsExactly(older, newer);
        assertThat(orderService.listStoreOrders(store, OrderStatus.PICKING, new Paging(0, 20)).orders())
                .extracting(OrderDetails::id).containsExactly(picking);
        assertThat(orderService.listStoreOrders(newStoreId(), OrderStatus.CONFIRMED, new Paging(0, 20)).orders())
                .isEmpty();
    }

    @Test
    void placeOrderWhenOnlineShouldSavePaymentAndOpenItAtGatewayAfterCommit() {
        CheckoutDetails checkout = checkout(binay);

        PlacedOrder placed = placed(orderService.placeOrder(placeOnline(binay, checkout.id())));

        OrderDetails order = placed.order();
        assertThat(placed.newlyPlaced()).isTrue();
        assertThat(order.status()).isEqualTo(OrderStatus.PAYMENT_PENDING);
        assertThat(order.paymentMethod()).isEqualTo(PaymentMethod.ONLINE);
        assertThat(order.history()).containsExactly(new OrderStatusChange(OrderStatus.PAYMENT_PENDING, NOW,
                StatusChangeSource.CUSTOMER, binay));
        assertThat(order.payment().orderId()).isEqualTo(order.id().value());
        assertThat(order.payment().accountId()).isEqualTo(binay);
        assertThat(order.payment().amount()).isEqualTo(rupees("99"));
        assertThat(order.payment().status()).isEqualTo(PaymentStatus.PENDING);
        assertThat(order.promisedBy()).isNull();
        assertThat(order.payment().gatewayOrderId()).isEqualTo("order_" + order.payment().id().value());
        assertThat(payments.callsFor(order.id().value())).containsExactly("start " + order.id().value());
        verify(inventory).holdUntilPicked(reservationOf(checkout));
        verify(carts).emptyCart(binay);
        assertThat(orderService.findOrder(binay, order.id())).contains(order);
        assertThat(orderService.listOrders(binay, new Paging(0, 20)).orders()).containsExactly(order);
        assertThat(orderService.listStoreOrders(store, OrderStatus.CONFIRMED, new Paging(0, 20)).orders()).isEmpty();
    }

    @Test
    void placeOrderWhenNoGatewayReachableShouldStillPlaceAndAllowRestart() {
        payments.takeGatewayDown(true);
        CheckoutDetails checkout = checkout(binay);
        OrderDetails order = placed(orderService.placeOrder(placeOnline(binay, checkout.id()))).order();

        assertThat(order.status()).isEqualTo(OrderStatus.PAYMENT_PENDING);
        assertThat(order.payment().gatewayOrderId()).isNull();
        assertThat(failure(orderService.startPayment(binay, order.id())))
                .isEqualTo(new OrderPaymentFailure.GatewayUnavailable(order.id()));

        payments.takeGatewayDown(false);
        OrderDetails started = started(orderService.startPayment(binay, order.id()));
        PlacedOrder placedAgain = placed(orderService.placeOrder(placeOnline(binay, checkout.id())));

        assertThat(started.payment().gatewayOrderId()).isEqualTo("order_" + order.payment().id().value());
        assertThat(placedAgain.newlyPlaced()).isFalse();
        assertThat(placedAgain.order()).isEqualTo(started);
        assertThat(started(orderService.startPayment(binay, order.id()))).isEqualTo(started);
        assertThat(payments.callsFor(order.id().value())).hasSize(3);
        assertThat(ordersOf(binay)).isEqualTo(1);
    }

    @Test
    void startPaymentWhenOrderNotWaitingInTimeShouldRefuse() {
        OrderDetails cash = placed(orderService.placeOrder(place(binay, checkout(binay).id()))).order();
        payments.takeGatewayDown(true);
        AccountId someoneElse = newAccountId();
        OrderDetails online = placed(orderService.placeOrder(placeOnline(someoneElse, checkout(someoneElse).id())))
                .order();
        payments.takeGatewayDown(false);

        assertThat(failure(orderService.startPayment(binay, cash.id())))
                .isEqualTo(new OrderPaymentFailure.NotAwaitingPayment(cash.id(), OrderStatus.CONFIRMED));
        assertThat(failure(orderService.startPayment(binay, online.id())))
                .isEqualTo(new OrderPaymentFailure.OrderNotFound(online.id()));
        clock.moveBy(PAY_WITHIN);
        assertThat(failure(orderService.startPayment(someoneElse, online.id())))
                .isEqualTo(new OrderPaymentFailure.PaymentTimeRanOut(online.id()));
        assertThat(payments.callsFor(online.id().value())).hasSize(1);
        assertThat(cash.payment()).isNull();
    }

    @Test
    void paymentPaidShouldConfirmOrderBeforeStoreCanStart() {
        OrderDetails order = placed(orderService.placeOrder(placeOnline(binay, checkout(binay).id()))).order();

        assertThat(failure(orderService.changeStatus(order.id(), OrderStatus.CONFIRMED, staff))).isEqualTo(
                new OrderChangeFailure.NotAllowed(order.id(), OrderStatus.PAYMENT_PENDING, OrderStatus.CONFIRMED));
        assertThat(failure(orderService.changeStatus(order.id(), OrderStatus.PICKING, staff))).isEqualTo(
                new OrderChangeFailure.NotAllowed(order.id(), OrderStatus.PAYMENT_PENDING, OrderStatus.PICKING));
        clock.moveBy(Duration.ofMinutes(3));
        PaymentDetails paid = payments.pay(order.id().value());
        inTransaction(() -> paymentListener.paymentPaid(paid));

        OrderDetails confirmed = orderService.findOrder(binay, order.id()).orElseThrow();
        assertThat(confirmed.status()).isEqualTo(OrderStatus.CONFIRMED);
        assertThat(confirmed.history()).containsExactly(
                new OrderStatusChange(OrderStatus.PAYMENT_PENDING, NOW, StatusChangeSource.CUSTOMER, binay),
                new OrderStatusChange(OrderStatus.CONFIRMED, NOW.plus(Duration.ofMinutes(3)),
                        StatusChangeSource.PAYMENT, null));
        assertThat(confirmed.payment().status()).isEqualTo(PaymentStatus.PAID);
        assertThat(confirmed.promisedBy()).isEqualTo(NOW.plus(Duration.ofMinutes(18)));
        assertThat(changed(orderService.changeStatus(order.id(), OrderStatus.PICKING, staff)).status())
                .isEqualTo(OrderStatus.PICKING);
        verify(inventory, never()).releaseReservation(any());
    }

    @Test
    void paymentPaidWhenNoTransactionShouldThrowException() {
        OrderDetails order = placed(orderService.placeOrder(placeOnline(binay, checkout(binay).id()))).order();
        PaymentDetails paid = payments.pay(order.id().value());

        assertThatThrownBy(() -> paymentListener.paymentPaid(paid))
                .isInstanceOf(IllegalTransactionStateException.class);
        assertThat(orderService.findOrder(binay, order.id()).orElseThrow().status())
                .isEqualTo(OrderStatus.PAYMENT_PENDING);
    }

    @Test
    void paymentExpiredShouldCancelOrderAndReturnUnitsOnce() {
        CheckoutDetails checkout = checkout(binay);
        OrderDetails order = placed(orderService.placeOrder(placeOnline(binay, checkout.id()))).order();
        clock.moveBy(PAY_WITHIN);
        PaymentDetails expired = payments.expire(order.id().value());

        inTransaction(() -> paymentListener.paymentExpired(expired));
        inTransaction(() -> paymentListener.paymentExpired(expired));

        OrderDetails cancelled = orderService.findOrder(binay, order.id()).orElseThrow();
        assertThat(cancelled.status()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(cancelled.history()).containsExactly(
                new OrderStatusChange(OrderStatus.PAYMENT_PENDING, NOW, StatusChangeSource.CUSTOMER, binay),
                new OrderStatusChange(OrderStatus.CANCELLED, NOW.plus(PAY_WITHIN), StatusChangeSource.PAYMENT, null));
        assertThat(cancelled.payment().status()).isEqualTo(PaymentStatus.EXPIRED);
        verify(inventory, times(1)).releaseReservation(reservationOf(checkout));
    }

    @Test
    void cancelOrderWhenUnpaidOnlineShouldCancelPaymentFirst() {
        CheckoutDetails checkout = checkout(binay);
        OrderDetails order = placed(orderService.placeOrder(placeOnline(binay, checkout.id()))).order();

        OrderDetails cancelled = changed(orderService.cancelOrder(binay, order.id()));

        assertThat(cancelled.status()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(cancelled.payment().status()).isEqualTo(PaymentStatus.CANCELLED);
        assertThat(cancelled.payment().refund()).isNull();
        assertThat(cancelled.history()).last()
                .isEqualTo(new OrderStatusChange(OrderStatus.CANCELLED, NOW, StatusChangeSource.CUSTOMER, binay));
        assertThat(payments.callsFor(order.id().value())).containsExactly("start " + order.id().value(),
                "cancel " + order.id().value(), "refund " + order.id().value());
        verify(inventory).releaseReservation(reservationOf(checkout));
        assertThat(failure(orderService.cancelOrder(newAccountId(), order.id())))
                .isEqualTo(new OrderChangeFailure.OrderNotFound(order.id()));
    }

    @Test
    void cancelOrderWhenPaidOnlineShouldRefundOnce() {
        OrderDetails order = placed(orderService.placeOrder(placeOnline(binay, checkout(binay).id()))).order();
        PaymentDetails paid = payments.pay(order.id().value());
        inTransaction(() -> paymentListener.paymentPaid(paid));

        OrderDetails cancelled = changed(orderService.cancelOrder(binay, order.id()));
        OrderDetails cancelledAgain = changed(orderService.cancelOrder(binay, order.id()));

        assertThat(cancelled.status()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(cancelled.history()).extracting(OrderStatusChange::status).containsExactly(
                OrderStatus.PAYMENT_PENDING, OrderStatus.CONFIRMED, OrderStatus.CANCELLED);
        assertThat(cancelled.payment().status()).isEqualTo(PaymentStatus.PAID);
        assertThat(cancelled.payment().refund().status()).isEqualTo(RefundStatus.PENDING);
        assertThat(cancelled.payment().refund().reason()).isEqualTo(RefundReason.ORDER_CANCELLED);
        assertThat(cancelled.payment().refund().amount()).isEqualTo(order.total());
        assertThat(cancelledAgain).isEqualTo(cancelled);
        assertThat(payments.callsFor(order.id().value())).filteredOn(call -> call.startsWith("refund")).hasSize(1);
    }

    @Test
    void changeStatusWhenStoreCancelsPaidOnlineOrderShouldRefund() {
        CheckoutDetails checkout = checkout(binay);
        OrderDetails order = placed(orderService.placeOrder(placeOnline(binay, checkout.id()))).order();
        PaymentDetails paid = payments.pay(order.id().value());
        inTransaction(() -> paymentListener.paymentPaid(paid));
        changed(orderService.changeStatus(order.id(), OrderStatus.PICKING, staff));

        OrderDetails cancelled = changed(orderService.changeStatus(order.id(), OrderStatus.CANCELLED, staff));

        assertThat(cancelled.status()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(cancelled.payment().refund().status()).isEqualTo(RefundStatus.PENDING);
        assertThat(cancelled.payment().refund().amount()).isEqualTo(order.total());
        verify(inventory).releaseReservation(reservationOf(checkout));
    }

    @Test
    void cancelOrderWhenCashOnDeliveryShouldNotAskForRefund() {
        OrderDetails order = placed(orderService.placeOrder(place(binay, checkout(binay).id()))).order();

        OrderDetails cancelled = changed(orderService.cancelOrder(binay, order.id()));

        assertThat(cancelled.status()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(cancelled.payment()).isNull();
        assertThat(payments.callsFor(order.id().value())).isEmpty();
    }

    @Test
    void paymentPaidWhenOrderMissingOrNotWaitingShouldChangeNothing() {
        PaymentDetails stray = new PaymentDetails(new PaymentId(UUID.randomUUID()), UUID.randomUUID(), binay,
                rupees("10"), PaymentStatus.PAID, null, null, "pay_stray", 0, null, NOW, NOW.plus(PAY_WITHIN), NOW,
                null, null);
        inTransaction(() -> paymentListener.paymentPaid(stray));
        inTransaction(() -> paymentListener.paymentExpired(stray));

        OrderDetails order = placed(orderService.placeOrder(placeOnline(binay, checkout(binay).id()))).order();
        changed(orderService.cancelOrder(binay, order.id()));
        PaymentDetails late = payments.pay(order.id().value());
        inTransaction(() -> paymentListener.paymentPaid(late));

        assertThat(orderService.findOrder(binay, order.id()).orElseThrow().status())
                .isEqualTo(OrderStatus.CANCELLED);
        verify(inventory, times(1)).releaseReservation(any());
    }

    private CheckoutDetails checkout(AccountId accountId) {
        return success(checkoutService.startCheckout(new StartCheckoutCommand(accountId, HOME)));
    }

    private static PlaceOrderCommand place(AccountId accountId, CheckoutId checkoutId) {
        return new PlaceOrderCommand(accountId, checkoutId, PaymentMethod.CASH_ON_DELIVERY);
    }

    private static PlaceOrderCommand placeOnline(AccountId accountId, CheckoutId checkoutId) {
        return new PlaceOrderCommand(accountId, checkoutId, PaymentMethod.ONLINE);
    }

    private void inTransaction(Runnable work) {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> work.run());
    }

    private int ordersOf(AccountId accountId) {
        return jdbc.queryForObject("SELECT count(*) FROM ordering.orders WHERE account_id = ?", Integer.class,
                accountId.value());
    }

    private ReservationId reservationOf(CheckoutDetails checkout) {
        return new ReservationId(jdbc.queryForObject("SELECT reservation_id FROM ordering.checkouts WHERE id = ?",
                UUID.class, checkout.id().value()));
    }

    private Result<ReservationDetails, ReservationFailure> ended(ReservationId id, ReservationStatus status) {
        return Result.success(new ReservationDetails(id, store, List.of(), status, NOW, null, clock.instant()));
    }

    private static PlacedOrder placed(Result<PlacedOrder, PlaceOrderFailure> result) {
        return result.fold(placed -> placed, failure -> {
            throw new AssertionError("Failed: " + failure);
        });
    }

    private static OrderDetails started(Result<OrderDetails, OrderPaymentFailure> result) {
        return result.fold(order -> order, failure -> {
            throw new AssertionError("Failed: " + failure);
        });
    }

    private static OrderDetails changed(Result<OrderDetails, OrderChangeFailure> result) {
        return result.fold(order -> order, failure -> {
            throw new AssertionError("Failed: " + failure);
        });
    }

    private static <S, F> F failure(Result<S, F> result) {
        return result.fold(value -> {
            throw new AssertionError("Did not fail: " + value);
        }, failure -> failure);
    }
}