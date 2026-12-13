package com.binaydungdung.quickcommerce.delivery.configs;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DeliveryPropertiesTest {

    @Test
    void createWhenUnsetShouldUseDefaults() {
        DeliveryProperties properties = new DeliveryProperties(null, null, null);

        assertThat(properties.riderAssignment().interval()).isEqualTo(Duration.ofSeconds(15));
        assertThat(properties.estimate()).isEqualTo(new DeliveryProperties.Estimate(Duration.ofMinutes(5),
                Duration.ofMinutes(20), 15));
        assertThat(properties.capacity()).isEqualTo(new DeliveryProperties.Capacity(10, 2));
        assertThat(new DeliveryProperties.RiderAssignment(null).interval()).isEqualTo(Duration.ofSeconds(15));
    }

    @Test
    void createWhenIntervalIsNotPositiveShouldThrowException() {
        assertThatThrownBy(() -> new DeliveryProperties.RiderAssignment(Duration.ZERO))
                .hasMessage("delivery.rider-assignment.interval must be positive");
        assertThatThrownBy(() -> new DeliveryProperties.RiderAssignment(Duration.ofSeconds(-1)))
                .hasMessage("delivery.rider-assignment.interval must be positive");
    }

    @Test
    void createWhenEstimateIsInvalidShouldThrowException() {
        assertThatThrownBy(() -> new DeliveryProperties.Estimate(Duration.ofMinutes(-1), null, null))
                .hasMessage("delivery.estimate.pack-time must not be negative");
        assertThatThrownBy(() -> new DeliveryProperties.Estimate(null, Duration.ZERO, null))
                .hasMessage("delivery.estimate.round-trip must be positive");
        assertThatThrownBy(() -> new DeliveryProperties.Estimate(null, null, 0))
                .hasMessage("delivery.estimate.rider-speed-kmph must be between 1 and 100");
        assertThatThrownBy(() -> new DeliveryProperties.Estimate(null, null, 101))
                .hasMessage("delivery.estimate.rider-speed-kmph must be between 1 and 100");
        assertThat(new DeliveryProperties.Estimate(Duration.ZERO, null, null).packTime()).isZero();
    }

    @Test
    void createWhenCapacityTakesNoOrdersShouldThrowException() {
        assertThatThrownBy(() -> new DeliveryProperties.Capacity(-1, null))
                .hasMessage("delivery.capacity.base-orders must not be negative");
        assertThatThrownBy(() -> new DeliveryProperties.Capacity(null, -1))
                .hasMessage("delivery.capacity.orders-per-rider must not be negative");
        assertThatThrownBy(() -> new DeliveryProperties.Capacity(0, 0))
                .hasMessage("delivery.capacity must let a store take some orders");
        assertThat(new DeliveryProperties.Capacity(0, 3)).isEqualTo(new DeliveryProperties.Capacity(0, 3));
    }
}
