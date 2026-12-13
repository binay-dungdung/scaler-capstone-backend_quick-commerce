package com.binaydungdung.quickcommerce.inventory.configs;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InventoryPropertiesTest {

    @Test
    void createWhenUnsetShouldUseFiveLeftAndExpiryEveryThirtySeconds() {
        InventoryProperties properties = new InventoryProperties(null, null, null);

        assertThat(properties.fewLeftAt()).isEqualTo(5);
        assertThat(properties.reservationExpiry().interval()).isEqualTo(Duration.ofSeconds(30));
        assertThat(properties.reservationExpiry().batchSize()).isEqualTo(100);
        assertThat(properties.reservationCleanup().interval()).isEqualTo(Duration.ofHours(1));
        assertThat(properties.reservationCleanup().keepFor()).isEqualTo(Duration.ofDays(7));
        assertThat(properties.reservationCleanup().batchSize()).isEqualTo(1000);
    }

    @Test
    void createWhenFewLeftAtIsNegativeShouldThrowExceptionButAllowZero() {
        assertThatThrownBy(() -> new InventoryProperties(-1, null, null))
                .hasMessage("inventory.few-left-at must not be negative");
        assertThat(new InventoryProperties(0, null, null).fewLeftAt()).isZero();
    }

    @Test
    void createWhenIntervalIsZeroShouldThrowException() {
        assertThatThrownBy(() -> new InventoryProperties.ReservationExpiry(Duration.ZERO, null))
                .hasMessage("inventory.reservation-expiry.interval must be positive");
    }

    @Test
    void createWhenBatchSizeIsZeroShouldThrowException() {
        assertThatThrownBy(() -> new InventoryProperties.ReservationExpiry(null, 0))
                .hasMessage("inventory.reservation-expiry.batch-size must be at least 1");
    }

    @Test
    void createWhenCleanupValuesAreInvalidShouldThrowException() {
        assertThatThrownBy(() -> new InventoryProperties.ReservationCleanup(Duration.ZERO, null, null))
                .hasMessage("inventory.reservation-cleanup.interval must be positive");
        assertThatThrownBy(() -> new InventoryProperties.ReservationCleanup(null, Duration.ofHours(23), null))
                .hasMessage("inventory.reservation-cleanup.keep-for must be at least a day");
        assertThatThrownBy(() -> new InventoryProperties.ReservationCleanup(null, null, 0))
                .hasMessage("inventory.reservation-cleanup.batch-size must be at least 1");
    }
}
