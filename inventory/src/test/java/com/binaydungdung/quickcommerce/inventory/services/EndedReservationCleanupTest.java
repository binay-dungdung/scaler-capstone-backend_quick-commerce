package com.binaydungdung.quickcommerce.inventory.services;

import com.binaydungdung.quickcommerce.catalog.api.CatalogService;
import com.binaydungdung.quickcommerce.inventory.configs.InventoryConfiguration;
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

import static com.binaydungdung.quickcommerce.inventory.TestInventory.NOW;
import static org.assertj.core.api.Assertions.assertThat;

/** Batches of 2, so that the cleanup has to go round more than once. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({DefaultInventoryService.class, InventoryConfiguration.class})
@TestPropertySource(properties = "inventory.reservation-cleanup.batch-size=2")
class EndedReservationCleanupTest {

    @MockitoBean
    private StoreNetworkService stores;
    @MockitoBean
    private CatalogService catalog;
    @Autowired
    private EndedReservationCleanup cleanup;
    @Autowired
    private MovableClock clock;
    @Autowired
    private JdbcTemplate jdbc;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        TestPostgres.register(registry, "inventory");
    }

    @BeforeEach
    void setUp() {
        clock.moveTo(NOW);
        jdbc.update("DELETE FROM inventory.reservations");
    }

    @Test
    void reservationsThatEndedMoreThanAWeekAgoAreDeletedWithTheirItems() {
        UUID picked = addReservation("PICKED", NOW.minus(Duration.ofDays(8)));
        addReservation("RELEASED", NOW.minus(Duration.ofDays(9)));
        addReservation("EXPIRED", NOW.minus(Duration.ofDays(7)).minusSeconds(1));
        UUID endedRecently = addReservation("PICKED", NOW.minus(Duration.ofDays(6)));
        UUID heldForAnOrder = addReservation("ACTIVE", null);

        assertThat(cleanup.deleteOld()).isEqualTo(3);

        assertThat(jdbc.queryForList("SELECT id FROM inventory.reservations", UUID.class))
                .containsExactlyInAnyOrder(endedRecently, heldForAnOrder);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM inventory.reservation_items WHERE reservation_id = ?",
                Integer.class, picked)).isZero();
        assertThat(cleanup.deleteOld()).isZero();
    }

    /** Created a month ago, so that only ended_at decides. An active one is held for an order, with no expiry. */
    private UUID addReservation(String status, Instant endedAt) {
        UUID id = UUID.randomUUID();
        Instant createdAt = NOW.minus(Duration.ofDays(30));
        jdbc.update("""
                INSERT INTO inventory.reservations (id, store_id, status, created_at, expires_at, ended_at)
                VALUES (?, ?, ?, ?, ?, ?)""",
                id, UUID.randomUUID(), status, Timestamp.from(createdAt),
                status.equals("ACTIVE") ? null : Timestamp.from(createdAt.plus(Duration.ofMinutes(10))),
                endedAt == null ? null : Timestamp.from(endedAt));
        jdbc.update("""
                INSERT INTO inventory.reservation_items (reservation_id, position, product_id, quantity)
                VALUES (?, 0, ?, 1)""", id, UUID.randomUUID());
        return id;
    }
}
