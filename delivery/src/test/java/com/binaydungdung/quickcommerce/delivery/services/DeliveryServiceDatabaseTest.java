package com.binaydungdung.quickcommerce.delivery.services;

import com.binaydungdung.quickcommerce.delivery.TestDelivery;
import com.binaydungdung.quickcommerce.delivery.api.DeliveryChangeFailure;
import com.binaydungdung.quickcommerce.delivery.api.DeliveryDetails;
import com.binaydungdung.quickcommerce.delivery.api.DeliveryService;
import com.binaydungdung.quickcommerce.delivery.api.DeliveryStatus;
import com.binaydungdung.quickcommerce.delivery.api.DeliveryStatusChanged;
import com.binaydungdung.quickcommerce.delivery.api.DeliveryTracking;
import com.binaydungdung.quickcommerce.delivery.api.DeliveryTrackingService;
import com.binaydungdung.quickcommerce.delivery.api.RiderDelivery;
import com.binaydungdung.quickcommerce.delivery.api.RiderLocationService;
import com.binaydungdung.quickcommerce.delivery.api.RiderService;
import com.binaydungdung.quickcommerce.delivery.api.RiderStatus;
import com.binaydungdung.quickcommerce.delivery.api.ServingStoreEstimate;
import com.binaydungdung.quickcommerce.delivery.configs.DeliveryConfiguration;
import com.binaydungdung.quickcommerce.delivery.events.DeliveryEventPublisher;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.identity.api.account.AccountService;
import com.binaydungdung.quickcommerce.messaging.api.DirectEventPublisher;
import com.binaydungdung.quickcommerce.ordering.api.DeliveryEstimate;
import com.binaydungdung.quickcommerce.ordering.api.DeliveryEstimator;
import com.binaydungdung.quickcommerce.ordering.api.OrderChangeFailure;
import com.binaydungdung.quickcommerce.ordering.api.OrderDetails;
import com.binaydungdung.quickcommerce.ordering.api.OrderId;
import com.binaydungdung.quickcommerce.ordering.api.OrderService;
import com.binaydungdung.quickcommerce.ordering.api.OrderStatus;
import com.binaydungdung.quickcommerce.shared.domain.events.DomainEvent;
import com.binaydungdung.quickcommerce.shared.domain.events.DomainEventPublisher;
import com.binaydungdung.quickcommerce.shared.domain.geo.GeoPoint;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import com.binaydungdung.quickcommerce.shared.testing.MovableClock;
import com.binaydungdung.quickcommerce.shared.testing.TestPostgres;
import com.binaydungdung.quickcommerce.storenetwork.api.DarkStoreDetails;
import com.binaydungdung.quickcommerce.storenetwork.api.ServiceabilityFailure;
import com.binaydungdung.quickcommerce.storenetwork.api.ServingStore;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreNetworkService;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreStatus;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static com.binaydungdung.quickcommerce.delivery.services.RiderServiceDatabaseTest.failure;
import static com.binaydungdung.quickcommerce.delivery.services.RiderServiceDatabaseTest.success;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Deliveries on a real database, each call in its own transaction as in the app, with the identity, store and
 * ordering modules' services mocked. The store packing an order is the ordering module telling the listener.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({DefaultRiderService.class, DefaultDeliveryService.class, DefaultDeliveryEstimator.class,
        DefaultDeliveryTrackingService.class, DefaultRiderLocationService.class, RiderRoleListener.class,
        DeliveryOrderListener.class, DeliveryEventPublisher.class, DeliveryConfiguration.class})
class DeliveryServiceDatabaseTest {

    private static final AccountId OPERATOR = new AccountId(UUID.fromString("4c2f8d61-0b6e-4a8e-9a57-2f0d3c8b1e01"));

    @Autowired
    private DeliveryService service;
    @Autowired
    private DeliveryTrackingService tracking;
    @Autowired
    private RiderService riders;
    @Autowired
    private RiderLocationService locations;
    @Autowired
    private DeliveryOrderListener orderListener;
    @Autowired
    private RiderAssigner riderAssigner;
    @Autowired
    private DeliveryEstimator estimator;
    @Autowired
    private MovableClock clock;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @Autowired
    private MeterRegistry meters;
    @MockitoBean
    private DomainEventPublisher events;
    @MockitoBean
    private DirectEventPublisher publisher;
    @MockitoBean
    private StoreNetworkService stores;
    @MockitoBean
    private AccountService accountService;
    @MockitoBean
    private OrderService orders;

    private static final GeoPoint KORAMANGALA = new GeoPoint(12.9352, 77.6245);
    /** About 2 km north of the store: eight minutes and a few seconds for a rider at 15 km/h. */
    private static final GeoPoint TWO_KM_AWAY = new GeoPoint(12.9532, 77.6245);

    private final StoreId store = new StoreId(UUID.randomUUID());
    private final AccountId binay = AccountId.newId();

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        TestPostgres.register(registry, "delivery");
    }

    @BeforeEach
    void setUp() {
        jdbc.update("DELETE FROM delivery.deliveries");
        jdbc.update("DELETE FROM delivery.riders");
        clock.moveTo(TestDelivery.NOW);
        when(stores.findDarkStore(store)).thenReturn(Optional.of(new DarkStoreDetails(store, "Koramangala",
                "80 Feet Road", KORAMANGALA, 3000, ZoneId.of("Asia/Kolkata"), StoreStatus.ACTIVE,
                List.of(), TestDelivery.NOW)));
        when(accountService.holdsRole(any(), any())).thenReturn(true);
        when(orders.changeStatusForRider(any(), any(), any())).thenAnswer(call -> Result.success(
                TestDelivery.order(call.getArgument(0), store, binay, call.getArgument(1))));
        when(orders.findCustomer(any())).thenReturn(Optional.of(binay));
    }

    @Test
    void assignWhenOrderPackedShouldPickRiderWaitingLongest() {
        AccountId later = riderOnShift();
        clock.moveTo(TestDelivery.NOW.minus(Duration.ofMinutes(30)));
        AccountId earlier = riderOnShift();
        clock.moveTo(TestDelivery.NOW);

        OrderId order = pack();

        RiderDelivery current = service.findCurrentDelivery(earlier).orElseThrow();
        assertThat(current.delivery()).isEqualTo(new DeliveryDetails(order, store, DeliveryStatus.ASSIGNED, earlier,
                TestDelivery.NOW, TestDelivery.NOW, null, null, 1));
        assertThat(current.order().id()).isEqualTo(order);
        assertThat(current.store().name()).isEqualTo("Koramangala");
        assertThat(riders.findRider(earlier).orElseThrow().status()).isEqualTo(RiderStatus.ON_DELIVERY);
        assertThat(riders.findRider(later).orElseThrow().status()).isEqualTo(RiderStatus.AVAILABLE);
        assertThat(service.findCurrentDelivery(later)).isEmpty();
    }

    @Test
    void assignWhenNoRiderIsFreeShouldLeaveOrderWaiting() {
        AccountId offDuty = rider();

        OrderId order = pack();

        assertThat(service.listActiveDeliveries(store)).containsExactly(new DeliveryDetails(order, store,
                DeliveryStatus.WAITING_FOR_RIDER, null, TestDelivery.NOW, null, null, null, 0));
        assertThat(service.findCurrentDelivery(offDuty)).isEmpty();
    }

    @Test
    void pickUpAndDeliverShouldMoveOrderAndFreeRiderForNextOne() {
        AccountId rider = riderOnShift();
        OrderId first = pack();
        clock.moveBy(Duration.ofMinutes(1));
        OrderId second = pack();
        clock.moveBy(Duration.ofMinutes(4));

        DeliveryDetails pickedUp = success(service.pickUp(rider, first));
        clock.moveBy(Duration.ofMinutes(12));
        DeliveryDetails delivered = success(service.deliver(rider, first));

        assertThat(pickedUp.status()).isEqualTo(DeliveryStatus.PICKED_UP);
        assertThat(pickedUp.pickedUpAt()).isEqualTo(TestDelivery.NOW.plus(Duration.ofMinutes(5)));
        assertThat(delivered.status()).isEqualTo(DeliveryStatus.DELIVERED);
        assertThat(delivered.deliveredAt()).isEqualTo(clock.instant());
        verify(orders).changeStatusForRider(first, OrderStatus.OUT_FOR_DELIVERY, rider);
        verify(orders).changeStatusForRider(first, OrderStatus.DELIVERED, rider);
        DeliveryDetails next = service.findCurrentDelivery(rider).orElseThrow().delivery();
        assertThat(next.orderId()).isEqualTo(second);
        assertThat(next.assignedAt()).isEqualTo(clock.instant());
        assertThat(riders.findRider(rider).orElseThrow().status()).isEqualTo(RiderStatus.ON_DELIVERY);
        assertThat(service.listActiveDeliveries(store)).extracting(DeliveryDetails::orderId).containsExactly(second);
    }

    @Test
    void deliveryChangesShouldPublishEachWithNextVersion() {
        AccountId rider = riderOnShift();
        OrderId order = pack();
        success(service.pickUp(rider, order));
        success(service.deliver(rider, order));

        ArgumentCaptor<DomainEvent> published = ArgumentCaptor.forClass(DomainEvent.class);
        verify(events, atLeastOnce()).publish(published.capture());
        List<DeliveryStatusChanged> changes = published.getAllValues().stream()
                .filter(DeliveryStatusChanged.class::isInstance)
                .map(DeliveryStatusChanged.class::cast)
                .toList();
        assertThat(changes).extracting(DeliveryStatusChanged::status, DeliveryStatusChanged::version,
                        DeliveryStatusChanged::riderId)
                .containsExactly(tuple(DeliveryStatus.WAITING_FOR_RIDER, 0L, null),
                        tuple(DeliveryStatus.ASSIGNED, 1L, rider.value()),
                        tuple(DeliveryStatus.PICKED_UP, 2L, rider.value()),
                        tuple(DeliveryStatus.DELIVERED, 3L, rider.value()));
        assertThat(changes).allSatisfy(change -> {
            assertThat(change.orderId()).isEqualTo(order.value());
            assertThat(change.storeId()).isEqualTo(store.value());
            assertThat(change.customerId()).isEqualTo(binay.value());
            assertThat(change.previousRiderId()).isNull();
            assertThat(change.topic()).isEqualTo(DeliveryStatusChanged.TOPIC);
            assertThat(change.key()).isEqualTo(order.value().toString());
        });
    }

    @Test
    void findRiderDeliveryShouldReturnOrderUntilDelivered() {
        AccountId rider = riderOnShift();
        assertThat(tracking.findRiderDelivery(rider)).isEmpty();

        OrderId order = pack();
        assertThat(tracking.findRiderDelivery(rider)).hasValueSatisfying(delivery -> {
            assertThat(delivery.orderId()).isEqualTo(order);
            assertThat(delivery.status()).isEqualTo(DeliveryStatus.ASSIGNED);
            assertThat(delivery.version()).isEqualTo(1);
        });
        success(service.pickUp(rider, order));
        assertThat(tracking.findRiderDelivery(rider)).hasValueSatisfying(delivery ->
                assertThat(delivery.status()).isEqualTo(DeliveryStatus.PICKED_UP));
        success(service.deliver(rider, order));
        assertThat(tracking.findRiderDelivery(rider)).isEmpty();
    }

    @Test
    void deliverWhenNothingWaitingShouldMakeRiderAvailable() {
        AccountId rider = riderOnShift();
        OrderId order = pack();
        success(service.pickUp(rider, order));

        success(service.deliver(rider, order));

        assertThat(riders.findRider(rider).orElseThrow().status()).isEqualTo(RiderStatus.AVAILABLE);
        assertThat(service.findCurrentDelivery(rider)).isEmpty();
        assertThat(service.listActiveDeliveries(store)).isEmpty();
    }

    @Test
    void pickUpWhenCalledTwiceShouldChangeNothing() {
        AccountId rider = riderOnShift();
        OrderId order = pack();

        DeliveryDetails pickedUp = success(service.pickUp(rider, order));
        clock.moveBy(Duration.ofMinutes(1));
        assertThat(success(service.pickUp(rider, order))).isEqualTo(pickedUp);
        DeliveryDetails delivered = success(service.deliver(rider, order));
        clock.moveBy(Duration.ofMinutes(1));
        assertThat(success(service.deliver(rider, order))).isEqualTo(delivered);

        verify(orders, times(1)).changeStatusForRider(order, OrderStatus.OUT_FOR_DELIVERY, rider);
        verify(orders, times(1)).changeStatusForRider(order, OrderStatus.DELIVERED, rider);
    }

    @Test
    void pickUpWhenNotOwnOrderOrBackwardShouldRefuse() {
        AccountId rider = riderOnShift();
        AccountId other = riderOnShift();
        OrderId order = pack();
        OrderId unknown = new OrderId(UUID.randomUUID());
        AccountId given = service.findCurrentDelivery(rider).isPresent() ? rider : other;
        AccountId notGiven = given.equals(rider) ? other : rider;

        assertThat(failure(service.pickUp(notGiven, order)))
                .isEqualTo(new DeliveryChangeFailure.DeliveryNotFound(order));
        assertThat(failure(service.pickUp(given, unknown)))
                .isEqualTo(new DeliveryChangeFailure.DeliveryNotFound(unknown));
        assertThat(failure(service.deliver(given, order))).isEqualTo(new DeliveryChangeFailure.NotAllowed(order,
                DeliveryStatus.ASSIGNED, DeliveryStatus.DELIVERED));
        success(service.pickUp(given, order));
        success(service.deliver(given, order));
        assertThat(failure(service.pickUp(given, order))).isEqualTo(new DeliveryChangeFailure.NotAllowed(order,
                DeliveryStatus.DELIVERED, DeliveryStatus.PICKED_UP));
        assertThat(failure(service.deliver(notGiven, order)))
                .isEqualTo(new DeliveryChangeFailure.DeliveryNotFound(order));
    }

    @Test
    void pickUpWhenOrderingRefusesMoveShouldLeaveDeliveryAsItWas() {
        AccountId rider = riderOnShift();
        OrderId order = pack();
        when(orders.changeStatusForRider(order, OrderStatus.OUT_FOR_DELIVERY, rider)).thenReturn(Result.failure(
                new OrderChangeFailure.NotAllowed(order, OrderStatus.CANCELLED, OrderStatus.OUT_FOR_DELIVERY)));

        assertThatThrownBy(() -> service.pickUp(rider, order)).isInstanceOf(IllegalStateException.class);

        assertThat(service.findCurrentDelivery(rider).orElseThrow().delivery().status())
                .isEqualTo(DeliveryStatus.ASSIGNED);
    }

    @Test
    void orderStatusChangedShouldStartDeliveryOnlyOnPackedAndOnlyOnce() {
        OrderId order = new OrderId(UUID.randomUUID());

        for (OrderStatus status : OrderStatus.values()) {
            if (status != OrderStatus.PACKED) {
                tell(TestDelivery.order(order, store, binay, status));
            }
        }
        assertThat(service.listActiveDeliveries(store)).isEmpty();

        tell(TestDelivery.order(order, store, binay, OrderStatus.PACKED));
        clock.moveBy(Duration.ofMinutes(1));
        tell(TestDelivery.order(order, store, binay, OrderStatus.PACKED));

        assertThat(service.listActiveDeliveries(store)).singleElement()
                .satisfies(delivery -> assertThat(delivery.packedAt()).isEqualTo(TestDelivery.NOW));
    }

    @Test
    void packShouldKeepWhoseOrderItIs() {
        OrderId order = pack();

        assertThat(jdbc.queryForObject("SELECT customer_id FROM delivery.deliveries WHERE order_id = ?", UUID.class,
                order.value())).isEqualTo(binay.value());
    }

    @Test
    void trackDeliveryShouldShowRiderOnlyOnTheWayToOwnCustomer() {
        AccountId stranger = AccountId.newId();
        AccountId rider = rider();
        locations.keepLocation(rider, new GeoPoint(12.90, 77.60), clock.instant());
        clock.moveBy(Duration.ofMinutes(1));
        riders.startShift(rider);
        OrderId order = pack();

        assertThat(tracking.trackDelivery(stranger, order)).isEmpty();
        DeliveryTracking assigned = tracking.trackDelivery(binay, order).orElseThrow();
        assertThat(assigned.delivery().status()).isEqualTo(DeliveryStatus.ASSIGNED);
        assertThat(assigned.riderLocation()).isNull();

        success(service.pickUp(rider, order));
        DeliveryTracking noFreshLocation = tracking.trackDelivery(binay, order).orElseThrow();
        assertThat(noFreshLocation.riderLocation()).isNull();

        clock.moveBy(Duration.ofMinutes(2));
        locations.keepLocation(rider, new GeoPoint(12.95, 77.63), clock.instant());
        DeliveryTracking onTheWay = tracking.trackDelivery(binay, order).orElseThrow();
        assertThat(onTheWay.riderLocation()).isEqualTo(new GeoPoint(12.95, 77.63));
        assertThat(onTheWay.riderLocatedAt()).isEqualTo(clock.instant());

        success(service.deliver(rider, order));
        assertThat(tracking.trackDelivery(binay, order).orElseThrow().riderLocation()).isNull();
        verify(orders, never()).findOrder(any(), any());
    }

    @Test
    void trackDeliveryWhenOrderNotPackedShouldReturnEmpty() {
        assertThat(tracking.trackDelivery(binay, new OrderId(UUID.randomUUID()))).isEmpty();
    }

    @Test
    void assignWaitingShouldGiveOutOrdersNoStatusChangeReached() {
        OrderId order = new OrderId(UUID.randomUUID());
        AccountId rider = AccountId.newId();
        Timestamp now = Timestamp.from(TestDelivery.NOW);
        jdbc.update("""
                INSERT INTO delivery.deliveries (order_id, store_id, customer_id, status, packed_at)
                VALUES (?, ?, ?, 'WAITING_FOR_RIDER', ?)""", order.value(), store.value(), binay.value(), now);
        jdbc.update("""
                INSERT INTO delivery.riders (account_id, store_id, status, status_changed_at, added_by, added_at)
                VALUES (?, ?, 'AVAILABLE', ?, ?, ?)""", rider.value(), store.value(), now, OPERATOR.value(), now);

        assertThat(riderAssigner.assignWaiting()).isEqualTo(1);
        assertThat(riderAssigner.assignWaiting()).isZero();

        assertThat(service.listActiveDeliveries(store)).singleElement()
                .satisfies(delivery -> assertThat(delivery.riderId()).isEqualTo(rider));
        assertThat(riders.findRider(rider).orElseThrow().status()).isEqualTo(RiderStatus.ON_DELIVERY);
        verify(orders, never()).changeStatusForRider(any(), any(), any());
    }

    @Test
    void assignWaitingShouldRecordHowLongOrderWaitedForRider() {
        Timer riderWait = meters.timer("delivery.rider.wait");
        long countBefore = riderWait.count();
        double secondsBefore = riderWait.totalTime(TimeUnit.SECONDS);
        AccountId rider = AccountId.newId();
        Timestamp now = Timestamp.from(TestDelivery.NOW);
        jdbc.update("""
                INSERT INTO delivery.deliveries (order_id, store_id, customer_id, status, packed_at)
                VALUES (?, ?, ?, 'WAITING_FOR_RIDER', ?)""", UUID.randomUUID(), store.value(), binay.value(),
                Timestamp.from(TestDelivery.NOW.minus(Duration.ofMinutes(3))));
        jdbc.update("""
                INSERT INTO delivery.riders (account_id, store_id, status, status_changed_at, added_by, added_at)
                VALUES (?, ?, 'AVAILABLE', ?, ?, ?)""", rider.value(), store.value(), now, OPERATOR.value(), now);

        assertThat(riderAssigner.assignWaiting()).isEqualTo(1);

        assertThat(riderWait.count()).isEqualTo(countBefore + 1);
        assertThat(riderWait.totalTime(TimeUnit.SECONDS) - secondsBefore).isEqualTo(180);
    }

    @Test
    void assignWhenRidersStartTogetherShouldGiveEachAtMostOneOrder() throws Exception {
        List<OrderId> packed = List.of(pack(), pack(), pack());
        List<AccountId> team = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            team.add(rider());
        }
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(team.size());
        try {
            List<Future<?>> starts = new ArrayList<>();
            for (AccountId rider : team) {
                starts.add(pool.submit(() -> {
                    start.await();
                    return riders.startShift(rider);
                }));
            }
            start.countDown();
            for (Future<?> started : starts) {
                started.get();
            }
        } finally {
            pool.shutdown();
        }
        riderAssigner.assignWaiting();

        List<DeliveryDetails> given = service.listActiveDeliveries(store);
        assertThat(given).extracting(DeliveryDetails::orderId).containsExactlyInAnyOrderElementsOf(packed);
        assertThat(given).extracting(DeliveryDetails::status).containsOnly(DeliveryStatus.ASSIGNED);
        assertThat(given).extracting(DeliveryDetails::riderId).doesNotHaveDuplicates();
        assertThat(team).filteredOn(rider -> riders.findRider(rider).orElseThrow().status() == RiderStatus.AVAILABLE)
                .hasSize(2);
    }

    @Test
    void estimateWhenStoreIsQuietShouldReturnPackingAndRideRoundedUp() {
        assertThat(estimator.estimate(store, KORAMANGALA))
                .isEqualTo(new DeliveryEstimate(Duration.ofMinutes(5), false));
        assertThat(estimator.estimate(store, TWO_KM_AWAY))
                .isEqualTo(new DeliveryEstimate(Duration.ofMinutes(14), false));
    }

    @Test
    void estimateShouldCountRoundsOfOneOrderPerRiderOnShift() {
        riderOnShift();
        riderOnShift();
        pack();
        rider();
        when(orders.countOpenOrders(store)).thenReturn(5L);

        assertThat(estimator.estimate(store, KORAMANGALA))
                .isEqualTo(new DeliveryEstimate(Duration.ofMinutes(5 + 2 * 20), false));
    }

    @Test
    void estimateWhenOpenOrdersReachCapacityShouldSayStoreBusy() {
        when(orders.countOpenOrders(store)).thenReturn(9L);
        assertThat(estimator.estimate(store, KORAMANGALA).storeBusy()).isFalse();

        when(orders.countOpenOrders(store)).thenReturn(10L);
        assertThat(estimator.estimate(store, KORAMANGALA))
                .isEqualTo(new DeliveryEstimate(Duration.ofMinutes(5 + 10 * 20), true));

        riderOnShift();
        assertThat(estimator.estimate(store, KORAMANGALA).storeBusy()).isFalse();
        when(orders.countOpenOrders(store)).thenReturn(12L);
        assertThat(estimator.estimate(store, KORAMANGALA).storeBusy()).isTrue();
    }

    @Test
    void estimateDeliveryWhenLocationNotServedShouldReturnNoEstimate() {
        Instant opensAt = TestDelivery.NOW.plus(Duration.ofHours(2));
        when(stores.findServingStore(TWO_KM_AWAY))
                .thenReturn(Result.success(new ServingStore(store, "Koramangala", 2001)))
                .thenReturn(Result.failure(new ServiceabilityFailure.StoreClosed(store, "Koramangala", opensAt)));

        assertThat(success(service.estimateDelivery(TWO_KM_AWAY)))
                .isEqualTo(new ServingStoreEstimate(store, "Koramangala", Duration.ofMinutes(14), false));
        assertThat(failure(service.estimateDelivery(TWO_KM_AWAY)))
                .isEqualTo(new ServiceabilityFailure.StoreClosed(store, "Koramangala", opensAt));
        verify(orders, times(1)).countOpenOrders(store);
    }

    private AccountId rider() {
        AccountId rider = AccountId.newId();
        success(riders.addRider(store, rider, OPERATOR));
        return rider;
    }

    private AccountId riderOnShift() {
        AccountId rider = rider();
        riders.startShift(rider);
        return rider;
    }

    /** The store packs a new order: the ordering module tells the listener in the transaction that packs it. */
    private OrderId pack() {
        OrderId orderId = new OrderId(UUID.randomUUID());
        when(orders.findOrder(orderId))
                .thenReturn(Optional.of(TestDelivery.order(orderId, store, binay, OrderStatus.PACKED)));
        tell(TestDelivery.order(orderId, store, binay, OrderStatus.PACKED));
        return orderId;
    }

    private void tell(OrderDetails order) {
        new TransactionTemplate(transactionManager)
                .executeWithoutResult(status -> orderListener.orderStatusChanged(order));
    }
}
