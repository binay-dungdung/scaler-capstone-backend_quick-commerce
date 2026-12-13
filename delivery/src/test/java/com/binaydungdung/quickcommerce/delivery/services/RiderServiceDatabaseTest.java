package com.binaydungdung.quickcommerce.delivery.services;

import com.binaydungdung.quickcommerce.delivery.TestDelivery;
import com.binaydungdung.quickcommerce.delivery.api.AddRiderFailure;
import com.binaydungdung.quickcommerce.delivery.api.DeliveryService;
import com.binaydungdung.quickcommerce.delivery.api.DeliveryStatus;
import com.binaydungdung.quickcommerce.delivery.api.EndShiftFailure;
import com.binaydungdung.quickcommerce.delivery.api.RiderDetails;
import com.binaydungdung.quickcommerce.delivery.api.RiderService;
import com.binaydungdung.quickcommerce.delivery.api.RiderStatus;
import com.binaydungdung.quickcommerce.delivery.configs.DeliveryConfiguration;
import com.binaydungdung.quickcommerce.identity.api.account.AccountDeletionBlocker;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.identity.api.account.AccountService;
import com.binaydungdung.quickcommerce.identity.api.account.Role;
import com.binaydungdung.quickcommerce.ordering.api.OrderId;
import com.binaydungdung.quickcommerce.ordering.api.OrderService;
import com.binaydungdung.quickcommerce.ordering.api.OrderStatus;
import com.binaydungdung.quickcommerce.shared.audit.AuditActor;
import com.binaydungdung.quickcommerce.shared.audit.AuditRecorded;
import com.binaydungdung.quickcommerce.shared.audit.AuditTarget;
import com.binaydungdung.quickcommerce.shared.domain.events.DomainEventPublisher;
import com.binaydungdung.quickcommerce.shared.domain.geo.GeoPoint;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import com.binaydungdung.quickcommerce.shared.testing.MovableClock;
import com.binaydungdung.quickcommerce.shared.testing.TestPostgres;
import com.binaydungdung.quickcommerce.storenetwork.api.DarkStoreDetails;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreNetworkService;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreStatus;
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

import java.time.Duration;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * The rider service, the role listener and the account deletion listener on a real database, each call in its own transaction as in the app, with
 * the identity, store and ordering modules' services mocked.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({DefaultRiderService.class, DefaultDeliveryService.class, DefaultDeliveryEstimator.class,
        RiderRoleListener.class, RiderAccountDeletionListener.class, DeliveryOrderListener.class,
        DeliveryConfiguration.class})
class RiderServiceDatabaseTest {

    private static final AccountId OPERATOR = new AccountId(UUID.fromString("4c2f8d61-0b6e-4a8e-9a57-2f0d3c8b1e01"));

    @Autowired
    private RiderService service;
    @Autowired
    private DeliveryService deliveries;
    @Autowired
    private RiderRoleListener roleListener;
    @Autowired
    private RiderAccountDeletionListener deletionListener;
    @Autowired
    private DeliveryOrderListener orderListener;
    @Autowired
    private MovableClock clock;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @MockitoBean
    private StoreNetworkService stores;
    @MockitoBean
    private AccountService accountService;
    @MockitoBean
    private OrderService orders;
    @MockitoBean
    private DomainEventPublisher events;

    private final AccountId binay = AccountId.newId();
    private final StoreId koramangala = new StoreId(UUID.randomUUID());
    private final StoreId indiranagar = new StoreId(UUID.randomUUID());

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        TestPostgres.register(registry, "delivery");
    }

    @BeforeEach
    void setUp() {
        jdbc.update("DELETE FROM delivery.deliveries");
        jdbc.update("DELETE FROM delivery.riders");
        clock.moveTo(TestDelivery.NOW);
        when(stores.findDarkStore(any())).thenReturn(Optional.empty());
        when(stores.findDarkStore(koramangala)).thenReturn(Optional.of(store(koramangala)));
        when(stores.findDarkStore(indiranagar)).thenReturn(Optional.of(store(indiranagar)));
        when(accountService.holdsRole(binay, Role.RIDER)).thenReturn(true);
    }

    @Test
    void addRiderShouldBeOffDutyAtStore() {
        RiderDetails added = success(service.addRider(koramangala, binay, OPERATOR));

        assertThat(added).isEqualTo(new RiderDetails(binay, koramangala, RiderStatus.OFF_DUTY, TestDelivery.NOW,
                OPERATOR, TestDelivery.NOW));
        assertThat(service.findRider(binay)).contains(added);
        assertThat(service.listRiders(koramangala)).containsExactly(added);
        assertThat(service.listRiders(indiranagar)).isEmpty();
    }

    @Test
    void addRiderWhenAddedTwiceShouldKeepRiderAsIs() {
        RiderDetails first = success(service.addRider(koramangala, binay, OPERATOR));
        service.startShift(binay);
        clock.moveBy(Duration.ofMinutes(5));

        RiderDetails second = success(service.addRider(koramangala, binay, AccountId.newId()));

        assertThat(second.addedBy()).isEqualTo(first.addedBy());
        assertThat(second.status()).isEqualTo(RiderStatus.AVAILABLE);
        assertThat(service.listRiders(koramangala)).hasSize(1);
    }

    @Test
    void addRiderWhenAtAnotherStoreShouldRefuse() {
        success(service.addRider(koramangala, binay, OPERATOR));

        assertThat(failure(service.addRider(indiranagar, binay, OPERATOR)))
                .isEqualTo(new AddRiderFailure.AtAnotherStore(binay, koramangala));
        assertThat(service.removeRider(indiranagar, binay)).isFalse();
        assertThat(service.removeRider(koramangala, binay)).isTrue();
        assertThat(service.removeRider(koramangala, binay)).isFalse();
        assertThat(success(service.addRider(indiranagar, binay, OPERATOR)).storeId()).isEqualTo(indiranagar);
    }

    @Test
    void addRiderWhenNoRiderRoleOrUnknownStoreShouldRefuse() {
        AccountId customer = AccountId.newId();
        StoreId unknown = new StoreId(UUID.randomUUID());

        assertThat(failure(service.addRider(koramangala, customer, OPERATOR)))
                .isEqualTo(new AddRiderFailure.NotARider(customer));
        assertThat(failure(service.addRider(unknown, binay, OPERATOR)))
                .isEqualTo(new AddRiderFailure.StoreNotFound(unknown));
        assertThat(service.findRider(customer)).isEmpty();
        assertThat(service.findRider(binay)).isEmpty();
    }

    @Test
    void startShiftAndEndShiftShouldChangeStatusOnce() {
        success(service.addRider(koramangala, binay, OPERATOR));
        clock.moveBy(Duration.ofMinutes(10));

        RiderDetails started = service.startShift(binay).orElseThrow();
        clock.moveBy(Duration.ofMinutes(1));
        RiderDetails startedAgain = service.startShift(binay).orElseThrow();

        assertThat(started.status()).isEqualTo(RiderStatus.AVAILABLE);
        assertThat(started.statusChangedAt()).isEqualTo(TestDelivery.NOW.plus(Duration.ofMinutes(10)));
        assertThat(startedAgain).isEqualTo(started);

        clock.moveBy(Duration.ofHours(8));
        RiderDetails ended = success(service.endShift(binay));
        RiderDetails endedAgain = success(service.endShift(binay));

        assertThat(ended.status()).isEqualTo(RiderStatus.OFF_DUTY);
        assertThat(ended.statusChangedAt()).isEqualTo(clock.instant());
        assertThat(endedAgain).isEqualTo(ended);
    }

    @Test
    void startShiftWhenAccountIsNotRiderShouldRefuse() {
        assertThat(service.startShift(binay)).isEmpty();
        assertThat(failure(service.endShift(binay))).isEqualTo(new EndShiftFailure.NotARider(binay));
        assertThat(service.recordLocation(binay, new GeoPoint(12.93, 77.62))).isFalse();
    }

    @Test
    void startShiftShouldGiveRiderOrderWaitingLongest() {
        success(service.addRider(koramangala, binay, OPERATOR));
        OrderId first = pack(koramangala);
        clock.moveBy(Duration.ofMinutes(1));
        pack(koramangala);

        RiderDetails started = service.startShift(binay).orElseThrow();

        assertThat(started.status()).isEqualTo(RiderStatus.ON_DELIVERY);
        assertThat(deliveries.findCurrentDelivery(binay).orElseThrow().delivery().orderId()).isEqualTo(first);
    }

    @Test
    void endShiftWhenRiderCarriesOrderShouldRefuse() {
        success(service.addRider(koramangala, binay, OPERATOR));
        service.startShift(binay);
        pack(koramangala);

        assertThat(failure(service.endShift(binay))).isEqualTo(new EndShiftFailure.OnDelivery(binay));
        assertThat(service.startShift(binay).orElseThrow().status()).isEqualTo(RiderStatus.ON_DELIVERY);
    }

    @Test
    void removeRiderWhenBeforePickupShouldGiveOrderToNextFreeRider() {
        AccountId other = AccountId.newId();
        when(accountService.holdsRole(other, Role.RIDER)).thenReturn(true);
        success(service.addRider(koramangala, binay, OPERATOR));
        success(service.addRider(koramangala, other, OPERATOR));
        service.startShift(binay);
        OrderId order = pack(koramangala);
        service.startShift(other);

        assertThat(service.removeRider(koramangala, binay)).isTrue();

        assertThat(deliveries.findCurrentDelivery(other).orElseThrow().delivery().orderId()).isEqualTo(order);
        assertThat(service.findRider(other).orElseThrow().status()).isEqualTo(RiderStatus.ON_DELIVERY);
    }

    @Test
    void removeRiderWhenNoOneFreeShouldLeaveOrderWaiting() {
        success(service.addRider(koramangala, binay, OPERATOR));
        service.startShift(binay);
        OrderId order = pack(koramangala);

        assertThat(service.removeRider(koramangala, binay)).isTrue();

        assertThat(deliveries.listActiveDeliveries(koramangala)).singleElement().satisfies(delivery -> {
            assertThat(delivery.orderId()).isEqualTo(order);
            assertThat(delivery.status()).isEqualTo(DeliveryStatus.WAITING_FOR_RIDER);
            assertThat(delivery.riderId()).isNull();
            assertThat(delivery.assignedAt()).isNull();
        });
    }

    @Test
    void roleRevokedShouldRemoveRiderButKeepPickedUpOrder() {
        success(service.addRider(koramangala, binay, OPERATOR));
        service.startShift(binay);
        OrderId order = pack(koramangala);
        success(deliveries.pickUp(binay, order));

        inTransaction(() -> roleListener.roleRevoked(binay, Role.STORE_OPERATOR));
        assertThat(service.findRider(binay)).isPresent();

        inTransaction(() -> roleListener.roleRevoked(binay, Role.RIDER));
        assertThat(service.findRider(binay)).isEmpty();
        assertThat(service.listRiders(koramangala)).isEmpty();
        assertThat(deliveries.findCurrentDelivery(binay).orElseThrow().delivery().status())
                .isEqualTo(DeliveryStatus.PICKED_UP);
    }

    @Test
    void addRiderAndRemoveRiderShouldWriteToAuditLog() {
        success(service.addRider(koramangala, binay, OPERATOR));
        success(service.addRider(koramangala, binay, OPERATOR));
        service.removeRider(koramangala, binay);
        service.removeRider(koramangala, binay);

        ArgumentCaptor<AuditRecorded> audited = ArgumentCaptor.forClass(AuditRecorded.class);
        verify(events, atLeastOnce()).publish(audited.capture());
        assertThat(audited.getAllValues()).hasSize(2);
        assertThat(audited.getAllValues().get(0)).satisfies(record -> {
            assertThat(record.action()).isEqualTo("rider.added");
            assertThat(record.actor()).isEqualTo(AuditActor.account(OPERATOR.value()));
            assertThat(record.target()).isEqualTo(AuditTarget.of("account", binay.value()));
            assertThat(record.details()).isEqualTo(Map.of("storeId", koramangala.value().toString()));
        });
        assertThat(audited.getAllValues().get(1)).satisfies(record -> {
            assertThat(record.action()).isEqualTo("rider.removed");
            assertThat(record.actor()).isEqualTo(AuditActor.system());
            assertThat(record.target()).isEqualTo(AuditTarget.of("account", binay.value()));
        });
    }

    @Test
    void addRiderWhenRefusedShouldNotWriteToAuditLog() {
        failure(service.addRider(koramangala, AccountId.newId(), OPERATOR));

        verifyNoInteractions(events);
    }

    @Test
    void checkDeletionWhenAccountIsNotRiderShouldAllowDeletion() {
        assertThat(inTransaction(() -> deletionListener.checkDeletion(binay))).isEmpty();
    }

    @Test
    void checkDeletionWhenOrderIsOnlyAssignedShouldAllowDeletion() {
        success(service.addRider(koramangala, binay, OPERATOR));
        service.startShift(binay);
        pack(koramangala);

        assertThat(inTransaction(() -> deletionListener.checkDeletion(binay))).isEmpty();
    }

    @Test
    void checkDeletionWhenRiderPickedUpOrderShouldRefuse() {
        success(service.addRider(koramangala, binay, OPERATOR));
        service.startShift(binay);
        OrderId order = pack(koramangala);
        success(deliveries.pickUp(binay, order));
        clearInvocations(events);

        assertThat(inTransaction(() -> deletionListener.checkDeletion(binay)))
                .map(AccountDeletionBlocker::code)
                .contains("RIDER_ON_DELIVERY");
        verifyNoInteractions(events);
    }

    @Test
    void listRidersShouldReturnEarliestAddedFirst() {
        AccountId second = AccountId.newId();
        when(accountService.holdsRole(second, Role.RIDER)).thenReturn(true);
        RiderDetails first = success(service.addRider(koramangala, binay, OPERATOR));
        clock.moveBy(Duration.ofSeconds(1));
        RiderDetails later = success(service.addRider(koramangala, second, OPERATOR));

        assertThat(service.listRiders(koramangala)).isEqualTo(List.of(first, later));
    }

    @Test
    void recordLocationShouldKeepLastLocation() {
        success(service.addRider(koramangala, binay, OPERATOR));

        assertThat(service.recordLocation(binay, new GeoPoint(12.93, 77.62))).isTrue();
        clock.moveBy(Duration.ofSeconds(5));
        assertThat(service.recordLocation(binay, new GeoPoint(12.94, 77.63))).isTrue();

        assertThat(jdbc.queryForMap("SELECT last_latitude, last_longitude, located_at FROM delivery.riders "
                + "WHERE account_id = ?", binay.value()))
                .containsEntry("last_latitude", 12.94)
                .containsEntry("last_longitude", 77.63);
    }

    @Test
    void recordLocationWhenPointIsOlderShouldKeepNewer() {
        success(service.addRider(koramangala, binay, OPERATOR));
        service.recordLocation(binay, new GeoPoint(12.94, 77.63), TestDelivery.NOW.plusSeconds(10));

        service.recordLocation(binay, new GeoPoint(12.93, 77.62), TestDelivery.NOW.plusSeconds(5));

        assertThat(jdbc.queryForMap("SELECT last_latitude, last_longitude FROM delivery.riders "
                + "WHERE account_id = ?", binay.value()))
                .containsEntry("last_latitude", 12.94)
                .containsEntry("last_longitude", 77.63);
    }

    /** The store packs a new order: the ordering module tells the listener in the transaction that packs it. */
    private OrderId pack(StoreId store) {
        OrderId orderId = new OrderId(UUID.randomUUID());
        when(orders.findOrder(orderId))
                .thenReturn(Optional.of(TestDelivery.order(orderId, store, AccountId.newId(), OrderStatus.PACKED)));
        when(orders.changeStatusForRider(any(), any(), any())).thenAnswer(call -> Result.success(
                TestDelivery.order(call.getArgument(0), store, AccountId.newId(), call.getArgument(1))));
        inTransaction(() -> orderListener.orderStatusChanged(
                TestDelivery.order(orderId, store, AccountId.newId(), OrderStatus.PACKED)));
        return orderId;
    }

    private void inTransaction(Runnable work) {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> work.run());
    }

    private <T> T inTransaction(Supplier<T> work) {
        return new TransactionTemplate(transactionManager).execute(status -> work.get());
    }

    private static DarkStoreDetails store(StoreId id) {
        return new DarkStoreDetails(id, "Koramangala", "80 Feet Road", new GeoPoint(12.9352, 77.6245), 3000,
                ZoneId.of("Asia/Kolkata"), StoreStatus.ACTIVE, List.of(), TestDelivery.NOW);
    }

    static <S, F> F failure(Result<S, F> result) {
        return result.fold(success -> {
            throw new AssertionError("Expected failure but got " + success);
        }, failure -> failure);
    }

    static <S, F> S success(Result<S, F> result) {
        return result.fold(success -> success, failure -> {
            throw new AssertionError("Expected success but got " + failure);
        });
    }
}
