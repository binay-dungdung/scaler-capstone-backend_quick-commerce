package com.binaydungdung.quickcommerce.cart.services;

import com.binaydungdung.quickcommerce.cart.configs.CartConfiguration;
import com.binaydungdung.quickcommerce.catalog.api.CatalogService;
import com.binaydungdung.quickcommerce.inventory.api.InventoryService;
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

import static com.binaydungdung.quickcommerce.cart.TestCart.NOW;
import static org.assertj.core.api.Assertions.assertThat;

/** Batches of 2, so that the cleanup has to go round more than once. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({DefaultCartService.class, CartConfiguration.class})
@TestPropertySource(properties = "cart.cleanup.batch-size=2")
class CartCleanupTest {

    @MockitoBean
    private StoreNetworkService stores;
    @MockitoBean
    private CatalogService catalog;
    @MockitoBean
    private InventoryService inventory;
    @Autowired
    private CartCleanup cleanup;
    @Autowired
    private MovableClock clock;
    @Autowired
    private JdbcTemplate jdbc;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        TestPostgres.register(registry, "cart");
    }

    @BeforeEach
    void setUp() {
        clock.moveTo(NOW);
        jdbc.update("DELETE FROM cart.carts");
    }

    @Test
    void deleteOldWhenCartUnchangedForThirtyDaysShouldDeleteItWithItems() {
        UUID old = addCart(NOW.minus(Duration.ofDays(31)));
        addCart(NOW.minus(Duration.ofDays(40)));
        addCart(NOW.minus(Duration.ofDays(35)));
        UUID recent = addCart(NOW.minus(Duration.ofDays(29)));

        assertThat(cleanup.deleteOld()).isEqualTo(3);

        assertThat(jdbc.queryForList("SELECT id FROM cart.carts", UUID.class)).containsExactly(recent);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM cart.cart_items WHERE cart_id = ?", Integer.class, old))
                .isZero();
        assertThat(cleanup.deleteOld()).isZero();
    }

    private UUID addCart(Instant updatedAt) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO cart.carts (id, account_id, store_id, created_at, updated_at) VALUES (?, ?, ?, ?, ?)",
                id, UUID.randomUUID(), UUID.randomUUID(), Timestamp.from(updatedAt),
                Timestamp.from(updatedAt));
        jdbc.update("""
                INSERT INTO cart.cart_items (cart_id, product_id, product_name, pack_size, quantity, price_amount,
                    currency, added_at) VALUES (?, ?, 'Toned Milk', '500 ml', 1, 27, 'INR', ?)""",
                id, UUID.randomUUID(), Timestamp.from(updatedAt));
        return id;
    }
}