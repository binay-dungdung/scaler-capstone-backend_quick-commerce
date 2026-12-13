package com.binaydungdung.quickcommerce.ordering.services;

import com.binaydungdung.quickcommerce.cart.api.CartService;
import com.binaydungdung.quickcommerce.inventory.api.InventoryService;
import com.binaydungdung.quickcommerce.ordering.configs.OrderingConfiguration;
import com.binaydungdung.quickcommerce.ordering.repositories.OrderRepository;
import com.binaydungdung.quickcommerce.shared.testing.MovableClock;
import com.binaydungdung.quickcommerce.shared.testing.TestPostgres;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreNetworkService;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static com.binaydungdung.quickcommerce.ordering.TestOrdering.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * On a real database: orders are written straight to the table with the status and the time they moved to it. Every
 * test starts with no orders, so the numbers are the test's own. Stuck means CONFIRMED for more than 10 minutes.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({DefaultCheckoutService.class, OrderingConfiguration.class})
class ConfirmedOrderBacklogTest {

    @MockitoBean
    private StoreNetworkService stores;
    @MockitoBean
    private CartService carts;
    @MockitoBean
    private InventoryService inventory;
    @Autowired
    private OrderRepository orders;
    @Autowired
    private MovableClock clock;
    @Autowired
    private JdbcTemplate jdbc;

    private MeterRegistry meters;
    private ConfirmedOrderBacklog backlog;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        TestPostgres.register(registry, "ordering");
    }

    @BeforeEach
    void setUp() {
        clock.moveTo(NOW);
        jdbc.update("DELETE FROM ordering.order_status_changes");
        jdbc.update("DELETE FROM ordering.order_items");
        jdbc.update("DELETE FROM ordering.orders");
        meters = new SimpleMeterRegistry();
        backlog = new ConfirmedOrderBacklog(orders, Duration.ofMinutes(10), meters, clock);
    }

    @Test
    void theGaugesAreUnknownUntilTheFirstCheck() {
        assertThat(stuck()).isNaN();
        assertThat(oldestAgeSeconds()).isNaN();
    }

    @Test
    void ordersConfirmedForMoreThanTenMinutesAreCountedAndTheOldestAgeGrowsBetweenChecks() {
        addOrder("CONFIRMED", NOW.minus(Duration.ofMinutes(25)));
        addOrder("CONFIRMED", NOW.minus(Duration.ofMinutes(10)));
        addOrder("CONFIRMED", NOW.minus(Duration.ofMinutes(9)));
        addOrder("PICKING", NOW.minus(Duration.ofHours(2)));
        addOrder("PAYMENT_PENDING", NOW.minus(Duration.ofHours(3)));

        backlog.check();

        assertThat(stuck()).isEqualTo(2);
        assertThat(oldestAgeSeconds()).isEqualTo(25 * 60);
        clock.moveBy(Duration.ofSeconds(30));
        assertThat(oldestAgeSeconds()).isEqualTo(25 * 60 + 30);
    }

    @Test
    void noConfirmedOrderMeansNothingStuckAndAnAgeOfZero() {
        addOrder("DELIVERED", NOW.minus(Duration.ofHours(1)));

        backlog.check();

        assertThat(stuck()).isZero();
        assertThat(oldestAgeSeconds()).isZero();
    }

    @Test
    void theStuckOrdersAreListedLongestWaitingFirst() {
        UUID store = UUID.randomUUID();
        UUID waitingLongest = addOrder("CONFIRMED", NOW.minus(Duration.ofMinutes(40)), store);
        UUID waitingLess = addOrder("CONFIRMED", NOW.minus(Duration.ofMinutes(20)), store);
        addOrder("CONFIRMED", NOW.minus(Duration.ofMinutes(5)), store);

        assertThat(orders.findStuck(NOW.minus(Duration.ofMinutes(10)), PageRequest.of(0, 10)))
                .extracting(OrderRepository.StuckOrder::getId, OrderRepository.StuckOrder::getStoreId)
                .containsExactly(tuple(waitingLongest, store), tuple(waitingLess, store));
    }

    @Test
    void aFailedCheckKeepsTheLastNumbers() {
        OrderRepository failing = mock(OrderRepository.class);
        when(failing.findConfirmed(any()))
                .thenReturn(confirmed(1, NOW.minus(Duration.ofMinutes(15))))
                .thenThrow(new DataAccessResourceFailureException("database down"));
        meters = new SimpleMeterRegistry();
        ConfirmedOrderBacklog failingBacklog = new ConfirmedOrderBacklog(failing, Duration.ofMinutes(10), meters,
                clock);

        failingBacklog.check();
        clock.moveBy(Duration.ofMinutes(1));
        failingBacklog.check();

        assertThat(stuck()).isEqualTo(1);
        assertThat(oldestAgeSeconds()).isEqualTo(16 * 60);
    }

    private double stuck() {
        return meters.get("ordering.orders.confirmed.stuck").gauge().value();
    }

    private double oldestAgeSeconds() {
        return meters.get("ordering.orders.confirmed.oldest.age").timeGauge().value(TimeUnit.SECONDS);
    }

    private static OrderRepository.ConfirmedOrders confirmed(long stuck, Instant oldestConfirmedAt) {
        return new OrderRepository.ConfirmedOrders() {
            @Override
            public long getStuck() {
                return stuck;
            }

            @Override
            public Instant getOldestConfirmedAt() {
                return oldestConfirmedAt;
            }
        };
    }

    private UUID addOrder(String status, Instant movedToStatusAt) {
        return addOrder(status, movedToStatusAt, UUID.randomUUID());
    }

    private UUID addOrder(String status, Instant movedToStatusAt, UUID storeId) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO ordering.orders (id, account_id, store_id, checkout_id, reservation_id, status,
                    payment_method, address_text, latitude, longitude, placed_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, 'Flat 4B, Indiranagar', 12.9716, 77.6412, ?, ?)""",
                id, UUID.randomUUID(), storeId, UUID.randomUUID(), UUID.randomUUID(), status,
                status.equals("PAYMENT_PENDING") ? "ONLINE" : "CASH_ON_DELIVERY",
                Timestamp.from(movedToStatusAt.minus(Duration.ofMinutes(1))), Timestamp.from(movedToStatusAt));
        return id;
    }
}
