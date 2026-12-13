package com.binaydungdung.quickcommerce.inventory.models;

import com.binaydungdung.quickcommerce.inventory.api.ReservationStatus;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static com.binaydungdung.quickcommerce.inventory.TestInventory.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReservationTest {

    private static final UUID STORE = UUID.fromString("8a0f6f43-4b8e-4f0e-9a52-3f1d0c6d2b11");
    private static final UUID MILK = UUID.fromString("6b7e0c55-1f3a-4f7e-8d2b-6c0a9e4d1a01");
    private static final UUID BREAD = UUID.fromString("6b7e0c55-1f3a-4f7e-8d2b-6c0a9e4d1a02");

    @Test
    void holdShouldBeActiveUntilHoldRunsOut() {
        Reservation reservation = Reservation.hold(STORE,
                List.of(new ReservedItem(MILK, 2), new ReservedItem(BREAD, 1)), NOW, Duration.ofMinutes(15));

        assertThat(reservation.getId()).isNotNull();
        assertThat(reservation.getStoreId()).isEqualTo(STORE);
        assertThat(reservation.getItems()).extracting(ReservedItem::getProductId).containsExactly(MILK, BREAD);
        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.ACTIVE);
        assertThat(reservation.isActive()).isTrue();
        assertThat(reservation.getCreatedAt()).isEqualTo(NOW);
        assertThat(reservation.getExpiresAt()).isEqualTo(NOW.plus(Duration.ofMinutes(15)));
        assertThat(reservation.getEndedAt()).isNull();
        assertThat(reservation.isNew()).isTrue();
    }

    @Test
    void hasRunOutWhenAtExpiresAtShouldReturnTrue() {
        Reservation reservation = Reservation.hold(STORE, List.of(new ReservedItem(MILK, 1)), NOW,
                Duration.ofMinutes(15));

        assertThat(reservation.hasRunOut(NOW.plus(Duration.ofMinutes(15)).minusNanos(1))).isFalse();
        assertThat(reservation.hasRunOut(NOW.plus(Duration.ofMinutes(15)))).isTrue();
    }

    @Test
    void getItemsShouldNotAllowChanges() {
        Reservation reservation = Reservation.hold(STORE, List.of(new ReservedItem(MILK, 1)), NOW,
                Duration.ofMinutes(15));

        assertThatThrownBy(() -> reservation.getItems().add(new ReservedItem(BREAD, 1)))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void holdWhenItemsOrHoldMissingShouldThrowException() {
        assertThatThrownBy(() -> Reservation.hold(STORE, List.of(), NOW, Duration.ofMinutes(15)))
                .hasMessage("a reservation needs at least one item");
        assertThatThrownBy(() -> Reservation.hold(STORE, List.of(new ReservedItem(MILK, 1)), NOW, Duration.ZERO))
                .hasMessage("holdFor must be more than zero");
    }

    @Test
    void createItemWhenQuantityIsBelowOneShouldThrowException() {
        assertThatThrownBy(() -> new ReservedItem(MILK, 0)).hasMessage("quantity must be at least 1, was 0");
    }
}