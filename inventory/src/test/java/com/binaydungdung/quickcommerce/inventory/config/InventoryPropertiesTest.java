package com.binaydungdung.quickcommerce.inventory.config;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InventoryPropertiesTest {

    @Test
    void unsetValuesFallBackToFiveLeftAndAnExpiryRunEveryThirtySeconds() {
        InventoryProperties properties = new InventoryProperties(null, null);

        assertThat(properties.fewLeftAt()).isEqualTo(5);
        assertThat(properties.reservationExpiry().interval()).isEqualTo(Duration.ofSeconds(30));
        assertThat(properties.reservationExpiry().batchSize()).isEqualTo(100);
    }

    @Test
    void aNegativeFewLeftAtIsRejectedButZeroTurnsItOff() {
        assertThatThrownBy(() -> new InventoryProperties(-1, null))
                .hasMessage("inventory.few-left-at must not be negative");
        assertThat(new InventoryProperties(0, null).fewLeftAt()).isZero();
    }

    @Test
    void aZeroIntervalIsRejected() {
        assertThatThrownBy(() -> new InventoryProperties.ReservationExpiry(Duration.ZERO, null))
                .hasMessage("inventory.reservation-expiry.interval must be positive");
    }

    @Test
    void anEmptyBatchIsRejected() {
        assertThatThrownBy(() -> new InventoryProperties.ReservationExpiry(null, 0))
                .hasMessage("inventory.reservation-expiry.batch-size must be at least 1");
    }
}