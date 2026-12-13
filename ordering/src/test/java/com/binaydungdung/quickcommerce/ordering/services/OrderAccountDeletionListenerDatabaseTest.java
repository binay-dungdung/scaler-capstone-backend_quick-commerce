package com.binaydungdung.quickcommerce.ordering.services;

import com.binaydungdung.quickcommerce.cart.api.CartDetails;
import com.binaydungdung.quickcommerce.cart.api.CartService;
import com.binaydungdung.quickcommerce.identity.api.account.AccountDeletionBlocker;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.inventory.api.InventoryService;
import com.binaydungdung.quickcommerce.inventory.api.ReservationDetails;
import com.binaydungdung.quickcommerce.inventory.api.ReservationFailure;
import com.binaydungdung.quickcommerce.inventory.api.ReservationId;
import com.binaydungdung.quickcommerce.inventory.api.ReservationStatus;
import com.binaydungdung.quickcommerce.inventory.api.ReserveStockCommand;
import com.binaydungdung.quickcommerce.ordering.api.CheckoutDetails;
import com.binaydungdung.quickcommerce.ordering.api.CheckoutService;
import com.binaydungdung.quickcommerce.ordering.api.DeliveryEstimate;
import com.binaydungdung.quickcommerce.ordering.api.DeliveryEstimator;
import com.binaydungdung.quickcommerce.ordering.api.OrderId;
import com.binaydungdung.quickcommerce.ordering.api.OrderService;
import com.binaydungdung.quickcommerce.ordering.api.OrderStatus;
import com.binaydungdung.quickcommerce.ordering.api.OrderStatusListener;
import com.binaydungdung.quickcommerce.ordering.api.PaymentMethod;
import com.binaydungdung.quickcommerce.ordering.api.PlaceOrderCommand;
import com.binaydungdung.quickcommerce.ordering.api.PlaceOrderFailure;
import com.binaydungdung.quickcommerce.ordering.api.PlacedOrder;
import com.binaydungdung.quickcommerce.ordering.api.StartCheckoutCommand;
import com.binaydungdung.quickcommerce.ordering.configs.OrderingConfiguration;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import com.binaydungdung.quickcommerce.shared.testing.MovableClock;
import com.binaydungdung.quickcommerce.shared.testing.TestPostgres;
import com.binaydungdung.quickcommerce.storenetwork.api.ServingStore;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreNetworkService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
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
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

import static com.binaydungdung.quickcommerce.ordering.TestOrdering.HOME;
import static com.binaydungdung.quickcommerce.ordering.TestOrdering.NOW;
import static com.binaydungdung.quickcommerce.ordering.TestOrdering.cartItem;
import static com.binaydungdung.quickcommerce.ordering.TestOrdering.newAccountId;
import static com.binaydungdung.quickcommerce.ordering.TestOrdering.newStoreId;
import static com.binaydungdung.quickcommerce.ordering.TestOrdering.rupees;
import static com.binaydungdung.quickcommerce.ordering.services.CheckoutServiceDatabaseTest.success;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The account deletion listener on a real database, with orders made through the order services as a customer would
 * make them and the store, cart and inventory modules mocked. The identity module calls the listener inside its
 * deleting transaction, so a test does too. Every test uses a new account and a new store.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({DefaultCheckoutService.class, DefaultOrderService.class, OrderAccountDeletionListener.class,
        OrderingConfiguration.class})
class OrderAccountDeletionListenerDatabaseTest {

    private final AccountId binay = newAccountId();
    private final AccountId staff = newAccountId();
    private final StoreId store = newStoreId();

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
    private OrderAccountDeletionListener listener;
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
        when(estimator.estimate(any(), any())).thenReturn(new DeliveryEstimate(Duration.ofMinutes(15), false));
        when(stores.findServingStore(any())).thenReturn(Result.success(new ServingStore(store, "Indiranagar", 900)));
        when(carts.getCart(any())).thenAnswer(call -> new CartDetails(store,
                List.of(cartItem("Toned Milk", 2, "27")), rupees("54"), false, false));
        when(inventory.reserveStock(any())).thenAnswer(call -> {
            ReserveStockCommand command = call.getArgument(0);
            Instant now = clock.instant();
            return Result.success(new ReservationDetails(new ReservationId(UUID.randomUUID()), command.storeId(),
                    command.items(), ReservationStatus.ACTIVE, now, now.plus(command.holdFor()), null));
        });
        when(inventory.holdUntilPicked(any())).thenAnswer(call -> ended(call.getArgument(0), ReservationStatus.ACTIVE));
        when(inventory.releaseReservation(any()))
                .thenAnswer(call -> ended(call.getArgument(0), ReservationStatus.RELEASED));
    }

    @Test
    void checkDeletionWhenNothingIsOpenShouldAllowDeletion() {
        assertThat(inTransaction(() -> listener.checkDeletion(binay))).isEmpty();
        verify(inventory, never()).releaseReservation(any());
    }

    @Test
    void checkDeletionWhenCheckoutIsOpenShouldEndItAndGiveUnitsBack() {
        CheckoutDetails checkout = checkout();

        assertThat(inTransaction(() -> listener.checkDeletion(binay))).isEmpty();

        assertThat(checkoutStatus(checkout)).isEqualTo("REPLACED");
        verify(inventory).releaseReservation(reservationOf(checkout));
        assertThat(placeFailure(checkout)).isNotNull();
    }

    @Test
    void checkDeletionWhenOrderIsOpenShouldRefuse() {
        place(checkout());

        assertThat(inTransaction(() -> listener.checkDeletion(binay)))
                .map(AccountDeletionBlocker::code)
                .contains("ACCOUNT_HAS_OPEN_ORDERS");
    }

    @Test
    void checkDeletionWhenOrdersAreDeliveredOrCancelledShouldAllowDeletion() {
        OrderId delivered = place(checkout());
        orderService.changeStatus(delivered, OrderStatus.PICKING, staff);
        orderService.changeStatus(delivered, OrderStatus.PACKED, staff);
        orderService.changeStatusForRider(delivered, OrderStatus.OUT_FOR_DELIVERY, staff);
        orderService.changeStatusForRider(delivered, OrderStatus.DELIVERED, staff);
        OrderId cancelled = place(checkout());
        orderService.cancelOrder(binay, cancelled);

        assertThat(inTransaction(() -> listener.checkDeletion(binay))).isEmpty();
    }

    @Test
    void accountDeletedShouldEraseAddressesButKeepOrders() {
        CheckoutDetails checkout = checkout();
        OrderId order = place(checkout);
        orderService.cancelOrder(binay, order);
        AccountId someoneElse = newAccountId();
        CheckoutDetails theirs = success(checkoutService.startCheckout(new StartCheckoutCommand(someoneElse, HOME)));

        inTransaction(() -> listener.accountDeleted(binay));

        Map<String, Object> erased = jdbc.queryForMap(
                "SELECT address_text, latitude, longitude FROM ordering.orders WHERE id = ?", order.value());
        assertThat(erased).containsEntry("address_text", OrderAccountDeletionListener.ERASED_ADDRESS)
                .containsEntry("latitude", 12.97)
                .containsEntry("longitude", 77.64);
        assertThat(jdbc.queryForObject("SELECT address_text FROM ordering.checkouts WHERE id = ?", String.class,
                checkout.id().value())).isEqualTo(OrderAccountDeletionListener.ERASED_ADDRESS);
        assertThat(jdbc.queryForObject("SELECT address_text FROM ordering.checkouts WHERE id = ?", String.class,
                theirs.id().value())).isEqualTo(HOME.text());
        assertThat(orderService.findOrder(order).orElseThrow().status()).isEqualTo(OrderStatus.CANCELLED);
    }

    @Test
    void checkDeletionWhenCalledOutsideTransactionShouldThrowException() {
        assertThatThrownBy(() -> listener.checkDeletion(binay))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    private CheckoutDetails checkout() {
        return success(checkoutService.startCheckout(new StartCheckoutCommand(binay, HOME)));
    }

    private OrderId place(CheckoutDetails checkout) {
        return orderService.placeOrder(new PlaceOrderCommand(binay, checkout.id(), PaymentMethod.CASH_ON_DELIVERY))
                .fold(placed -> placed.order().id(), failure -> {
                    throw new AssertionError("Failed: " + failure);
                });
    }

    private PlaceOrderFailure placeFailure(CheckoutDetails checkout) {
        Result<PlacedOrder, PlaceOrderFailure> result = orderService.placeOrder(
                new PlaceOrderCommand(binay, checkout.id(), PaymentMethod.CASH_ON_DELIVERY));
        return result.fold(placed -> {
            throw new AssertionError("Placed an order from an ended checkout: " + placed);
        }, failure -> failure);
    }

    private String checkoutStatus(CheckoutDetails checkout) {
        return jdbc.queryForObject("SELECT status FROM ordering.checkouts WHERE id = ?", String.class,
                checkout.id().value());
    }

    private ReservationId reservationOf(CheckoutDetails checkout) {
        return new ReservationId(jdbc.queryForObject("SELECT reservation_id FROM ordering.checkouts WHERE id = ?",
                UUID.class, checkout.id().value()));
    }

    private Result<ReservationDetails, ReservationFailure> ended(
            ReservationId id, ReservationStatus status) {
        return Result.success(new ReservationDetails(id, store, List.of(), status, NOW, null, clock.instant()));
    }

    private <T> T inTransaction(Supplier<T> work) {
        return new TransactionTemplate(transactionManager).execute(status -> work.get());
    }

    private void inTransaction(Runnable work) {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> work.run());
    }
}
