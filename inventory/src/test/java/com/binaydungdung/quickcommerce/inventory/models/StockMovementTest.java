package com.binaydungdung.quickcommerce.inventory.models;

import com.binaydungdung.quickcommerce.inventory.api.MovementKind;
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
    private static final UUID BINAY = UUID.fromString("0f3c9a52-7d1e-4b6a-8c2f-5e9d1a7b3c40");

    @Test
    void receivedShouldHaveRecordedByButNoReasonOrReservation() {
        StockMovement movement = StockMovement.received(STORE, MILK, 24, BINAY, NOW);

        assertThat(movement.getKind()).isEqualTo(MovementKind.RECEIVED);
        assertThat(movement.getQuantity()).isEqualTo(24);
        assertThat(movement.getWriteOffReason()).isNull();
        assertThat(movement.getReservationId()).isNull();
        assertThat(movement.getRecordedBy()).isEqualTo(BINAY);
        assertThat(movement.getCreatedAt()).isEqualTo(NOW);
    }

    @Test
    void writtenOffShouldKeepReasonAndRecordedBy() {
        StockMovement movement = StockMovement.writtenOff(STORE, MILK, 2, WriteOffReason.DAMAGED, BINAY, NOW);

        assertThat(movement.getKind()).isEqualTo(MovementKind.WRITTEN_OFF);
        assertThat(movement.getWriteOffReason()).isEqualTo(WriteOffReason.DAMAGED);
        assertThat(movement.getRecordedBy()).isEqualTo(BINAY);
    }

    @Test
    void receivedAndWrittenOffWhenRecordedByMissingShouldThrowException() {
        assertThatThrownBy(() -> StockMovement.received(STORE, MILK, 24, null, NOW))
                .hasMessage("recordedBy must not be null");
        assertThatThrownBy(() -> StockMovement.writtenOff(STORE, MILK, 2, WriteOffReason.LOST, null, NOW))
                .hasMessage("recordedBy must not be null");
    }

    @Test
    void forReservationShouldPointAtReservation() {
        ReservedItem item = new ReservedItem(MILK, 3);
        Reservation reservation = Reservation.hold(STORE, List.of(item), NOW, Duration.ofMinutes(15));

        StockMovement movement = StockMovement.forReservation(MovementKind.RESERVED, reservation, item, NOW);

        assertThat(movement.getStoreId()).isEqualTo(STORE);
        assertThat(movement.getProductId()).isEqualTo(MILK);
        assertThat(movement.getQuantity()).isEqualTo(3);
        assertThat(movement.getReservationId()).isEqualTo(reservation.getId());
        assertThat(movement.getRecordedBy()).isNull();
    }

    @Test
    void forReservationWhenKindIsReceiptOrWriteOffShouldThrowException() {
        ReservedItem item = new ReservedItem(MILK, 3);
        Reservation reservation = Reservation.hold(STORE, List.of(item), NOW, Duration.ofMinutes(15));

        assertThatThrownBy(() -> StockMovement.forReservation(MovementKind.RECEIVED, reservation, item, NOW))
                .hasMessage("RECEIVED is not a reservation movement");
        assertThatThrownBy(() -> StockMovement.forReservation(MovementKind.WRITTEN_OFF, reservation, item, NOW))
                .hasMessage("WRITTEN_OFF is not a reservation movement");
    }

    @Test
    void receivedWhenQuantityIsBelowOneShouldThrowException() {
        assertThatThrownBy(() -> StockMovement.received(STORE, MILK, 0, BINAY, NOW))
                .hasMessage("quantity must be at least 1, was 0");
    }
}