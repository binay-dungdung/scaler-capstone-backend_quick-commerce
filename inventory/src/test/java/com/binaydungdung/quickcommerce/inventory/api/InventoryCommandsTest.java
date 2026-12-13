package com.binaydungdung.quickcommerce.inventory.api;

import com.binaydungdung.quickcommerce.catalog.api.ProductId;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static com.binaydungdung.quickcommerce.inventory.TestInventory.STAFF;
import static com.binaydungdung.quickcommerce.inventory.TestInventory.newProductId;
import static com.binaydungdung.quickcommerce.inventory.TestInventory.newStoreId;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InventoryCommandsTest {

    private static final StoreId STORE = newStoreId();
    private static final ProductId MILK = newProductId();

    @Test
    void createWhenQuantityOutsideOneToHundredThousandShouldThrowException() {
        assertThat(new ReceiveStockCommand(STORE, MILK, 100_000, STAFF).quantity()).isEqualTo(100_000);
        assertThatThrownBy(() -> new ReceiveStockCommand(STORE, MILK, 0, STAFF))
                .hasMessage("quantity must be between 1 and 100000, was 0");
        assertThatThrownBy(() -> new WriteOffStockCommand(STORE, MILK, 100_001, WriteOffReason.LOST, STAFF))
                .hasMessage("quantity must be between 1 and 100000, was 100001");
        assertThatThrownBy(() -> new WriteOffStockCommand(STORE, MILK, 1, null, STAFF))
                .hasMessage("reason must not be null");
    }

    @Test
    void createWhenRecordedByIsMissingShouldThrowException() {
        assertThatThrownBy(() -> new ReceiveStockCommand(STORE, MILK, 1, null))
                .hasMessage("recordedBy must not be null");
        assertThatThrownBy(() -> new WriteOffStockCommand(STORE, MILK, 1, WriteOffReason.LOST, null))
                .hasMessage("recordedBy must not be null");
    }

    @Test
    void createItemWhenQuantityOutsideOneToThousandShouldThrowException() {
        assertThat(new ReservationItem(MILK, 1000).quantity()).isEqualTo(1000);
        assertThatThrownBy(() -> new ReservationItem(MILK, 0))
                .hasMessage("quantity must be between 1 and 1000, was 0");
        assertThatThrownBy(() -> new ReservationItem(MILK, 1001))
                .hasMessage("quantity must be between 1 and 1000, was 1001");
    }

    @Test
    void createReservationWhenItemsOutsideOneToHundredShouldThrowException() {
        assertThatThrownBy(() -> new ReserveStockCommand(STORE, List.of(), Duration.ofMinutes(15)))
                .hasMessage("items must have 1 to 100 entries, had 0");
        List<ReservationItem> tooMany = new ArrayList<>();
        for (int i = 0; i < 101; i++) {
            tooMany.add(new ReservationItem(newProductId(), 1));
        }
        assertThatThrownBy(() -> new ReserveStockCommand(STORE, tooMany, Duration.ofMinutes(15)))
                .hasMessage("items must have 1 to 100 entries, had 101");
    }

    @Test
    void createReservationWhenProductRepeatsShouldThrowException() {
        assertThatThrownBy(() -> new ReserveStockCommand(STORE,
                List.of(new ReservationItem(MILK, 1), new ReservationItem(MILK, 2)), Duration.ofMinutes(15)))
                .hasMessage("product " + MILK.value() + " appears more than once");
    }

    @Test
    void createReservationWhenHoldIsNotPositiveOrOverAnHourShouldThrowException() {
        List<ReservationItem> items = List.of(new ReservationItem(MILK, 1));

        assertThat(new ReserveStockCommand(STORE, items, Duration.ofHours(1)).holdFor()).isEqualTo(Duration.ofHours(1));
        assertThatThrownBy(() -> new ReserveStockCommand(STORE, items, Duration.ZERO))
                .hasMessage("holdFor must be more than zero and at most PT1H");
        assertThatThrownBy(() -> new ReserveStockCommand(STORE, items, Duration.ofMinutes(61)))
                .hasMessage("holdFor must be more than zero and at most PT1H");
    }

    @Test
    void createReservationShouldCopyItems() {
        List<ReservationItem> items = new ArrayList<>(List.of(new ReservationItem(MILK, 1)));
        ReserveStockCommand command = new ReserveStockCommand(STORE, items, Duration.ofMinutes(15));

        items.clear();

        assertThat(command.items()).hasSize(1);
        assertThatThrownBy(() -> command.items().add(new ReservationItem(newProductId(), 1)))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}