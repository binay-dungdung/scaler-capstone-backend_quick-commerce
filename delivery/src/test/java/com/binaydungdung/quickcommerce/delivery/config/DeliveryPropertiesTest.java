package com.binaydungdung.quickcommerce.delivery.config;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DeliveryPropertiesTest {

    @Test
    void unsetValuesFallBackToARiderAssignmentEveryFifteenSeconds() {
        assertThat(new DeliveryProperties(null).riderAssignment().interval()).isEqualTo(Duration.ofSeconds(15));
        assertThat(new DeliveryProperties.RiderAssignment(null).interval()).isEqualTo(Duration.ofSeconds(15));
    }

    @Test
    void aZeroOrNegativeIntervalStopsTheAppFromStarting() {
        assertThatThrownBy(() -> new DeliveryProperties.RiderAssignment(Duration.ZERO))
                .hasMessage("delivery.rider-assignment.interval must be positive");
        assertThatThrownBy(() -> new DeliveryProperties.RiderAssignment(Duration.ofSeconds(-1)))
                .hasMessage("delivery.rider-assignment.interval must be positive");
    }
}
