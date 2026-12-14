package com.binaydungdung.quickcommerce.delivery.services;

import com.binaydungdung.quickcommerce.delivery.TestDelivery;
import com.binaydungdung.quickcommerce.delivery.api.RiderLocationRecorded;
import com.binaydungdung.quickcommerce.delivery.api.RiderLocationService;
import com.binaydungdung.quickcommerce.delivery.api.RiderService;
import com.binaydungdung.quickcommerce.delivery.configs.DeliveryConfiguration;
import com.binaydungdung.quickcommerce.delivery.events.DeliveryEventPublisher;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.identity.api.account.AccountService;
import com.binaydungdung.quickcommerce.identity.api.account.Role;
import com.binaydungdung.quickcommerce.messaging.api.DirectEventPublisher;
import com.binaydungdung.quickcommerce.ordering.api.OrderId;
import com.binaydungdung.quickcommerce.ordering.api.OrderService;
import com.binaydungdung.quickcommerce.ordering.api.OrderStatus;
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

import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Sharing a location on a real database, with Kafka replaced by a mocked publisher that either takes the point or
 * does not.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({DefaultRiderLocationService.class, DefaultRiderService.class, DefaultDeliveryService.class,
        DefaultDeliveryEstimator.class, DeliveryOrderListener.class, DeliveryEventPublisher.class,
        DeliveryConfiguration.class})
class RiderLocationServiceDatabaseTest {

    private static final AccountId OPERATOR = new AccountId(UUID.fromString("4c2f8d61-0b6e-4a8e-9a57-2f0d3c8b1e01"));

    @Autowired
    private RiderLocationService service;
    @Autowired
    private RiderService riderService;
    @Autowired
    private DeliveryOrderListener orderListener;
    @Autowired
    private MovableClock clock;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @MockitoBean
    private DirectEventPublisher publisher;
    @MockitoBean
    private DomainEventPublisher events;
    @MockitoBean
    private StoreNetworkService stores;
    @MockitoBean
    private AccountService accountService;
    @MockitoBean
    private OrderService orders;

    private final AccountId binay = AccountId.newId();
    private final StoreId koramangala = new StoreId(UUID.randomUUID());

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        TestPostgres.register(registry, "delivery");
    }

    @BeforeEach
    void setUp() {
        jdbc.update("DELETE FROM delivery.deliveries");
        jdbc.update("DELETE FROM delivery.riders");
        clock.moveTo(TestDelivery.NOW);
        when(stores.findDarkStore(koramangala)).thenReturn(Optional.of(new DarkStoreDetails(koramangala,
                "Koramangala", "80 Feet Road", new GeoPoint(12.9352, 77.6245), 3000, ZoneId.of("Asia/Kolkata"),
                StoreStatus.ACTIVE, List.of(), TestDelivery.NOW)));
        when(accountService.holdsRole(binay, Role.RIDER)).thenReturn(true);
        when(publisher.publish(any())).thenReturn(true);
        when(orders.findCustomer(any())).thenAnswer(call -> Optional.of(AccountId.newId()));
    }

    @Test
    void shareLocationWhenCallerIsNotRiderShouldPublishNothing() {
        assertThat(service.shareLocation(binay, new GeoPoint(12.93, 77.62))).isFalse();

        verify(publisher, never()).publish(any());
    }

    @Test
    void shareLocationBetweenOrdersShouldPublishWithoutOrder() {
        riderService.addRider(koramangala, binay, OPERATOR);

        assertThat(service.shareLocation(binay, new GeoPoint(12.93, 77.62))).isTrue();

        assertThat(published()).usingRecursiveComparison().ignoringFields("eventId").isEqualTo(RiderLocationRecorded.of(binay.value(), koramangala.value(), null,
                12.93, 77.62, TestDelivery.NOW));
        assertThat(published().correlationId()).isEqualTo(binay.value());
        assertThat(lastLocation()).containsEntry("last_latitude", null);
    }

    @Test
    void shareLocationWhenCarryingOrderShouldPublishWithOrder() {
        riderService.addRider(koramangala, binay, OPERATOR);
        riderService.startShift(binay);
        OrderId orderId = pack();

        service.shareLocation(binay, new GeoPoint(12.93, 77.62));

        assertThat(published().orderId()).isEqualTo(orderId.value());
        assertThat(published().correlationId()).isEqualTo(orderId.value());
    }

    @Test
    void shareLocationWhenKafkaDoesNotTakeItShouldKeepLocationDirectly() {
        riderService.addRider(koramangala, binay, OPERATOR);
        when(publisher.publish(any())).thenReturn(false);

        assertThat(service.shareLocation(binay, new GeoPoint(12.93, 77.62))).isTrue();

        assertThat(lastLocation())
                .containsEntry("last_latitude", 12.93)
                .containsEntry("last_longitude", 77.62);
    }

    @Test
    void keepLocationShouldKeepLastLocation() {
        riderService.addRider(koramangala, binay, OPERATOR);

        assertThat(service.keepLocation(binay, new GeoPoint(12.93, 77.62), TestDelivery.NOW)).isTrue();
        assertThat(service.keepLocation(binay, new GeoPoint(12.94, 77.63), TestDelivery.NOW.plusSeconds(5))).isTrue();

        assertThat(lastLocation())
                .containsEntry("last_latitude", 12.94)
                .containsEntry("last_longitude", 77.63);
    }

    @Test
    void keepLocationWhenPointIsOlderShouldKeepNewer() {
        riderService.addRider(koramangala, binay, OPERATOR);
        service.keepLocation(binay, new GeoPoint(12.94, 77.63), TestDelivery.NOW.plusSeconds(10));

        assertThat(service.keepLocation(binay, new GeoPoint(12.93, 77.62), TestDelivery.NOW.plusSeconds(5))).isFalse();

        assertThat(lastLocation())
                .containsEntry("last_latitude", 12.94)
                .containsEntry("last_longitude", 77.63);
    }

    @Test
    void keepLocationWhenAccountIsNotRiderShouldReturnFalse() {
        assertThat(service.keepLocation(binay, new GeoPoint(12.93, 77.62), TestDelivery.NOW)).isFalse();
    }

    private RiderLocationRecorded published() {
        ArgumentCaptor<RiderLocationRecorded> event = ArgumentCaptor.forClass(RiderLocationRecorded.class);
        verify(publisher).publish(event.capture());
        return event.getValue();
    }

    private Map<String, Object> lastLocation() {
        return jdbc.queryForMap("SELECT last_latitude, last_longitude FROM delivery.riders WHERE account_id = ?",
                binay.value());
    }

    /** The store packs a new order: the ordering module tells the listener in the transaction that packs it. */
    private OrderId pack() {
        OrderId orderId = new OrderId(UUID.randomUUID());
        when(orders.findOrder(orderId)).thenReturn(Optional.of(
                TestDelivery.order(orderId, koramangala, AccountId.newId(), OrderStatus.PACKED)));
        when(orders.changeStatusForRider(any(), any(), any())).thenAnswer(call -> Result.success(
                TestDelivery.order(call.getArgument(0), koramangala, AccountId.newId(), call.getArgument(1))));
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> orderListener.orderStatusChanged(
                TestDelivery.order(orderId, koramangala, AccountId.newId(), OrderStatus.PACKED)));
        return orderId;
    }
}
