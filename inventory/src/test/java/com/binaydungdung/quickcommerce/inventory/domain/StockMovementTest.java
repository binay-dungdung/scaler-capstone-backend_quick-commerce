package com.binaydungdung.quickcommerce.inventory.domain;

import com.binaydungdung.quickcommerce.inventory.api.WriteOffReason;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static com.binaydungdung.quickcommerce.inventory.TestInventory.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StockMovementTest {

    private static final UUID STORE = UUID.fromString("8a0f6f43-4b8e-4f0e-9a52-3f1d0c6d2b11");
    private static final UUID MILK = UUID.fromString("6b7e0c55-1f3a-4f7e-8d2b-6c0a9e4d1a01");

    @Test
    void aReceiptHasNoReasonAndNoReservation() {
        StockMovement movement = StockMovement.received(STORE, MILK, 24, NOW);

        assertThat(movement.getKind()).isEqualTo(MovementKind.RECEIVED);
        assertThat(movement.getQuantity()).isEqualTo(24);
        assertThat(movement.getWriteOffReason()).isNull();
        assertThat(movement.getReservationId()).isNull();
        assertThat(movement.getCreatedAt()).isEqualTo(NOW);
    }

    @Test
    void aWriteOffKeepsItsReason() {
        StockMovement movement = StockMovement.writtenOff(STORE, MILK, 2, WriteOffReason.DAMAGED, NOW);

        assertThat(movement.getKind()).isEqualTo(MovementKind.WRITTEN_OFF);
        assertThat(movement.getWriteOffReason()).isEqualTo(WriteOffReason.DAMAGED);
    }

    @Test
    void aReservationMovementPointsAtItsReservation() {
        ReservedItem item = new ReservedItem(MILK, 3);
        Reservation reservation = Reservation.hold(STORE, List.of(item), NOW, Duration.ofMinutes(15));

        StockMovement movement = StockMovement.forReservation(MovementKind.RESERVED, reservation, item, NOW);

        assertThat(movement.getStoreId()).isEqualTo(STORE);
        assertThat(movement.getProductId()).isEqualTo(MILK);
        assertThat(movement.getQuantity()).isEqualTo(3);
        assertThat(movement.getReservationId()).isEqualTo(reservation.getId());
    }

    @Test
    void receiptsAndWriteOffsAreNotReservationMovements() {
        ReservedItem item = new ReservedItem(MILK, 3);
        Reservation reservation = Reservation.hold(STORE, List.of(item), NOW, Duration.ofMinutes(15));

        assertThatThrownBy(() -> StockMovement.forReservation(MovementKind.RECEIVED, reservation, item, NOW))
                .hasMessage("RECEIVED is not a reservation movement");
        assertThatThrownBy(() -> StockMovement.forReservation(MovementKind.WRITTEN_OFF, reservation, item, NOW))
                .hasMessage("WRITTEN_OFF is not a reservation movement");
    }

    @Test
    void aMovementMovesAtLeastOneUnit() {
        assertThatThrownBy(() -> StockMovement.received(STORE, MILK, 0, NOW))
                .hasMessage("quantity must be at least 1, was 0");
    }
}