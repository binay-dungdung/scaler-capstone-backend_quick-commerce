package com.binaydungdung.quickcommerce.inventory.repositories;

import com.binaydungdung.quickcommerce.inventory.models.Stock;
import com.binaydungdung.quickcommerce.shared.testing.TestPostgres;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static com.binaydungdung.quickcommerce.inventory.TestInventory.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The guarded statements, one at a time. Concurrent checkouts are tested in InventoryServiceDatabaseTest. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class StockRepositoryTest {

    private final UUID store = UUID.randomUUID();
    private final UUID milk = UUID.randomUUID();

    @Autowired
    private StockRepository stock;
    @Autowired
    private JdbcTemplate jdbc;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        TestPostgres.register(registry, "inventory");
    }

    @Test
    void receiveShouldCreateRowThenAddToIt() {
        stock.receive(store, milk, 10, NOW);
        stock.receive(store, milk, 5, NOW.plus(Duration.ofMinutes(1)));

        Stock row = stock.findByStoreIdAndProductId(store, milk).orElseThrow();
        assertThat(row.getOnHand()).isEqualTo(15);
        assertThat(row.getReserved()).isZero();
        assertThat(row.available()).isEqualTo(15);
        assertThat(row.getUpdatedAt()).isEqualTo(NOW.plus(Duration.ofMinutes(1)));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM inventory.stock WHERE store_id = ?", Long.class, store))
                .isOne();
    }

    @Test
    void reserveShouldHoldUnitsOnlyWhileEnoughAvailable() {
        stock.receive(store, milk, 3, NOW);

        assertThat(stock.reserve(store, milk, 2, NOW)).isEqualTo(1);
        assertThat(stock.reserve(store, milk, 2, NOW)).isZero();
        assertThat(stock.reserve(store, milk, 1, NOW)).isEqualTo(1);
        assertThat(stock.reserve(store, milk, 1, NOW)).isZero();

        Stock row = stock.findByStoreIdAndProductId(store, milk).orElseThrow();
        assertThat(row.getOnHand()).isEqualTo(3);
        assertThat(row.getReserved()).isEqualTo(3);
        assertThat(row.available()).isZero();
    }

    @Test
    void reserveWhenNoRowShouldReserveNothing() {
        assertThat(stock.reserve(store, milk, 1, NOW)).isZero();
        assertThat(stock.findByStoreIdAndProductId(store, milk)).isEmpty();
    }

    @Test
    void releaseShouldGiveBackHeldUnitsButNeverMore() {
        stock.receive(store, milk, 5, NOW);
        stock.reserve(store, milk, 3, NOW);

        assertThat(stock.release(store, milk, 4, NOW)).isZero();
        assertThat(stock.release(store, milk, 3, NOW)).isEqualTo(1);

        Stock row = stock.findByStoreIdAndProductId(store, milk).orElseThrow();
        assertThat(row.getOnHand()).isEqualTo(5);
        assertThat(row.getReserved()).isZero();
    }

    @Test
    void pickShouldTakeHeldUnitsOffShelf() {
        stock.receive(store, milk, 5, NOW);
        stock.reserve(store, milk, 2, NOW);

        assertThat(stock.pick(store, milk, 3, NOW)).isZero();
        assertThat(stock.pick(store, milk, 2, NOW)).isEqualTo(1);

        Stock row = stock.findByStoreIdAndProductId(store, milk).orElseThrow();
        assertThat(row.getOnHand()).isEqualTo(3);
        assertThat(row.getReserved()).isZero();
    }

    @Test
    void writeOffShouldNeverTouchHeldUnits() {
        stock.receive(store, milk, 5, NOW);
        stock.reserve(store, milk, 3, NOW);

        assertThat(stock.writeOff(store, milk, 3, NOW)).isZero();
        assertThat(stock.writeOff(store, milk, 2, NOW)).isEqualTo(1);

        Stock row = stock.findByStoreIdAndProductId(store, milk).orElseThrow();
        assertThat(row.getOnHand()).isEqualTo(3);
        assertThat(row.getReserved()).isEqualTo(3);
        assertThat(row.available()).isZero();
    }

    @Test
    void findByStoreIdAndProductIdInShouldReturnStockForManyProducts() {
        UUID bread = UUID.randomUUID();
        UUID eggs = UUID.randomUUID();
        stock.receive(store, milk, 1, NOW);
        stock.receive(store, bread, 2, NOW);
        stock.receive(UUID.randomUUID(), eggs, 3, NOW);

        List<Stock> found = stock.findByStoreIdAndProductIdIn(store, List.of(milk, bread, eggs));

        assertThat(found).extracting(Stock::getProductId).containsExactlyInAnyOrder(milk, bread);
    }

    @Test
    void saveWhenHeldExceedsOnHandShouldBeRejectedByDatabase() {
        stock.receive(store, milk, 2, NOW);

        assertThatThrownBy(() -> jdbc.update(
                "UPDATE inventory.stock SET reserved = 3 WHERE store_id = ? AND product_id = ?", store, milk))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("stock_quantities_check");
    }
}