package com.binaydungdung.quickcommerce.ordering.services;

import com.binaydungdung.quickcommerce.cart.api.CartService;
import com.binaydungdung.quickcommerce.inventory.api.InventoryService;
import com.binaydungdung.quickcommerce.ordering.configs.OrderingConfiguration;
import com.binaydungdung.quickcommerce.shared.testing.MovableClock;
import com.binaydungdung.quickcommerce.shared.testing.TestPostgres;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreNetworkService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static com.binaydungdung.quickcommerce.ordering.TestOrdering.NOW;
import static org.assertj.core.api.Assertions.assertThat;

/** Batches of 2, so that the cleanup has to go round more than once. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({DefaultCheckoutService.class, OrderingConfiguration.class})
@TestPropertySource(properties = "ordering.checkout-cleanup.batch-size=2")
class CheckoutCleanupTest {

    @MockitoBean
    private StoreNetworkService stores;
    @MockitoBean
    private CartService carts;
    @MockitoBean
    private InventoryService inventory;
    @Autowired
    private CheckoutCleanup cleanup;
    @Autowired
    private MovableClock clock;
    @Autowired
    private JdbcTemplate jdbc;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        TestPostgres.register(registry, "ordering");
    }

    @BeforeEach
    void setUp() {
        clock.moveTo(NOW);
        jdbc.update("DELETE FROM ordering.checkouts");
    }

    @Test
    void deleteOldWhenCheckoutOlderThanADayShouldDeleteWithItems() {
        UUID old = addCheckout(NOW.minus(Duration.ofHours(25)), "ORDERED");
        addCheckout(NOW.minus(Duration.ofDays(3)), "REPLACED");
        addCheckout(NOW.minus(Duration.ofDays(2)), "OPEN");
        UUID recent = addCheckout(NOW.minus(Duration.ofHours(23)), "OPEN");

        assertThat(cleanup.deleteOld()).isEqualTo(3);

        assertThat(jdbc.queryForList("SELECT id FROM ordering.checkouts", UUID.class)).containsExactly(recent);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ordering.checkout_items WHERE checkout_id = ?",
                Integer.class, old)).isZero();
        assertThat(cleanup.deleteOld()).isZero();
    }

    private UUID addCheckout(Instant createdAt, String status) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO ordering.checkouts (id, account_id, store_id, reservation_id, status, address_text,
                    latitude, longitude, created_at, expires_at, ended_at)
                VALUES (?, ?, ?, ?, ?, 'Flat 4B, Indiranagar', 12.9716, 77.6412, ?, ?, ?)""",
                id, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), status, Timestamp.from(createdAt),
                Timestamp.from(createdAt.plus(Duration.ofMinutes(10))),
                status.equals("OPEN") ? null : Timestamp.from(createdAt.plus(Duration.ofMinutes(1))));
        jdbc.update("""
                INSERT INTO ordering.checkout_items (checkout_id, position, product_id, product_name, pack_size,
                    quantity, price_amount, currency) VALUES (?, 0, ?, 'Toned Milk', '500 ml', 1, 27, 'INR')""",
                id, UUID.randomUUID());
        return id;
    }
}