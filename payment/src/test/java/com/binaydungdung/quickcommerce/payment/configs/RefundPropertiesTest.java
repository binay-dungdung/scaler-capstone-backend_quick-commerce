package com.binaydungdung.quickcommerce.payment.configs;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RefundPropertiesTest {

    @Test
    void createWhenUnsetShouldUseDefaults() {
        RefundProperties properties = new RefundProperties(null, null, null, null, null, null);

        assertThat(properties.interval()).isEqualTo(Duration.ofSeconds(30));
        assertThat(properties.batchSize()).isEqualTo(50);
        assertThat(properties.leaseFor()).isEqualTo(Duration.ofMinutes(2));
        assertThat(properties.firstRetryAfter()).isEqualTo(Duration.ofSeconds(30));
        assertThat(properties.maxRetryAfter()).isEqualTo(Duration.ofHours(1));
        assertThat(properties.checkEvery()).isEqualTo(Duration.ofHours(6));
    }

    @Test
    void retryAfterShouldDoubleAfterEachCallUpToMaximum() {
        RefundProperties properties = new RefundProperties(null, null, null, Duration.ofSeconds(30),
                Duration.ofMinutes(10), null);

        assertThat(properties.retryAfter(1)).isEqualTo(Duration.ofSeconds(30));
        assertThat(properties.retryAfter(2)).isEqualTo(Duration.ofMinutes(1));
        assertThat(properties.retryAfter(3)).isEqualTo(Duration.ofMinutes(2));
        assertThat(properties.retryAfter(5)).isEqualTo(Duration.ofMinutes(8));
        assertThat(properties.retryAfter(6)).isEqualTo(Duration.ofMinutes(10));
        assertThat(properties.retryAfter(1000)).isEqualTo(Duration.ofMinutes(10));
    }

    @Test
    void createWhenValuesAreInvalidShouldThrowException() {
        assertThatThrownBy(() -> new RefundProperties(Duration.ZERO, null, null, null, null, null))
                .hasMessageContaining("payment.refunds.interval");
        assertThatThrownBy(() -> new RefundProperties(null, 0, null, null, null, null))
                .hasMessageContaining("payment.refunds.batch-size");
        assertThatThrownBy(() -> new RefundProperties(null, null, Duration.ofSeconds(30), null, null, null))
                .hasMessageContaining("payment.refunds.lease-for");
        assertThatThrownBy(() -> new RefundProperties(null, null, null, Duration.ZERO, null, null))
                .hasMessageContaining("payment.refunds.first-retry-after");
        assertThatThrownBy(() -> new RefundProperties(null, null, null, Duration.ofMinutes(5), Duration.ofMinutes(1),
                null)).hasMessageContaining("payment.refunds.max-retry-after");
        assertThatThrownBy(() -> new RefundProperties(null, null, null, null, null, Duration.ofMinutes(1)))
                .hasMessageContaining("payment.refunds.check-every");
    }
}
