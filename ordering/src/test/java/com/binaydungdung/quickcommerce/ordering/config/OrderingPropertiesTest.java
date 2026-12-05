package com.binaydungdung.quickcommerce.ordering.config;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OrderingPropertiesTest {

    @Test
    void aCheckoutHoldsForTenMinutesAndIsKeptADayByDefault() {
        OrderingProperties properties = new OrderingProperties(null, null);

        assertThat(properties.checkoutHoldFor()).isEqualTo(Duration.ofMinutes(10));
        assertThat(properties.checkoutCleanup().interval()).isEqualTo(Duration.ofHours(1));
        assertThat(properties.checkoutCleanup().keepFor()).isEqualTo(Duration.ofDays(1));
        assertThat(properties.checkoutCleanup().batchSize()).isEqualTo(1000);
    }

    @Test
    void aHoldMustFitWhatTheInventoryAllows() {
        assertThat(new OrderingProperties(Duration.ofHours(1), null).checkoutHoldFor()).isEqualTo(Duration.ofHours(1));

        assertThatThrownBy(() -> new OrderingProperties(Duration.ZERO, null))
                .hasMessageContaining("ordering.checkout-hold-for");
        assertThatThrownBy(() -> new OrderingProperties(Duration.ofMinutes(61), null))
                .hasMessageContaining("ordering.checkout-hold-for");
    }

    @Test
    void nonsenseCleanupValuesStopTheAppFromStarting() {
        assertThatThrownBy(() -> new OrderingProperties.Cleanup(Duration.ZERO, null, null))
                .hasMessageContaining("ordering.checkout-cleanup.interval");
        assertThatThrownBy(() -> new OrderingProperties.Cleanup(null, Duration.ofHours(23), null))
                .hasMessageContaining("ordering.checkout-cleanup.keep-for");
        assertThatThrownBy(() -> new OrderingProperties.Cleanup(null, null, 0))
                .hasMessageContaining("ordering.checkout-cleanup.batch-size");
    }
}