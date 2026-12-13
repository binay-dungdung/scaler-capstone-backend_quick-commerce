package com.binaydungdung.quickcommerce.ordering.configs;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OrderingPropertiesTest {

    @Test
    void createWhenUnsetShouldHoldTenMinutesAndKeepADay() {
        OrderingProperties properties = new OrderingProperties(null, null, null);

        assertThat(properties.checkoutHoldFor()).isEqualTo(Duration.ofMinutes(10));
        assertThat(properties.checkoutCleanup().interval()).isEqualTo(Duration.ofHours(1));
        assertThat(properties.checkoutCleanup().keepFor()).isEqualTo(Duration.ofDays(1));
        assertThat(properties.checkoutCleanup().batchSize()).isEqualTo(1000);
        assertThat(properties.confirmedBacklog().checkInterval()).isEqualTo(Duration.ofMinutes(1));
        assertThat(properties.confirmedBacklog().stuckAfter()).isEqualTo(Duration.ofMinutes(10));
    }

    @Test
    void createWhenHoldExceedsInventoryLimitShouldThrowException() {
        assertThat(new OrderingProperties(Duration.ofHours(1), null, null).checkoutHoldFor())
                .isEqualTo(Duration.ofHours(1));

        assertThatThrownBy(() -> new OrderingProperties(Duration.ZERO, null, null))
                .hasMessageContaining("ordering.checkout-hold-for");
        assertThatThrownBy(() -> new OrderingProperties(Duration.ofMinutes(61), null, null))
                .hasMessageContaining("ordering.checkout-hold-for");
    }

    @Test
    void createWhenCleanupValuesAreInvalidShouldThrowException() {
        assertThatThrownBy(() -> new OrderingProperties.Cleanup(Duration.ZERO, null, null))
                .hasMessageContaining("ordering.checkout-cleanup.interval");
        assertThatThrownBy(() -> new OrderingProperties.Cleanup(null, Duration.ofHours(23), null))
                .hasMessageContaining("ordering.checkout-cleanup.keep-for");
        assertThatThrownBy(() -> new OrderingProperties.Cleanup(null, null, 0))
                .hasMessageContaining("ordering.checkout-cleanup.batch-size");
    }

    @Test
    void createWhenStuckAfterOutsideMinuteToDayShouldThrowException() {
        assertThat(new OrderingProperties.ConfirmedBacklog(null, Duration.ofMinutes(1)).stuckAfter())
                .isEqualTo(Duration.ofMinutes(1));
        assertThat(new OrderingProperties.ConfirmedBacklog(null, Duration.ofDays(1)).stuckAfter())
                .isEqualTo(Duration.ofDays(1));
        assertThatThrownBy(() -> new OrderingProperties.ConfirmedBacklog(null, Duration.ofSeconds(59)))
                .hasMessageContaining("ordering.confirmed-backlog.stuck-after");
        assertThatThrownBy(() -> new OrderingProperties.ConfirmedBacklog(null, Duration.ofHours(25)))
                .hasMessageContaining("ordering.confirmed-backlog.stuck-after");
        assertThatThrownBy(() -> new OrderingProperties.ConfirmedBacklog(Duration.ZERO, null))
                .hasMessageContaining("ordering.confirmed-backlog.check-interval");
    }
}
