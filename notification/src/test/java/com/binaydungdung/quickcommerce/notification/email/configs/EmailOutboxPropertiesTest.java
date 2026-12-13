package com.binaydungdung.quickcommerce.notification.email.configs;

import com.binaydungdung.quickcommerce.notification.email.configs.EmailOutboxProperties.Cleanup;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EmailOutboxPropertiesTest {

    @Test
    void createWhenUnsetShouldUseDefaults() {
        EmailOutboxProperties properties =
                new EmailOutboxProperties(null, null, null, null, null, null, null, null, null);

        assertThat(properties.interval()).isEqualTo(Duration.ofSeconds(2));
        assertThat(properties.batchSize()).isEqualTo(20);
        assertThat(properties.leaseFor()).isEqualTo(Duration.ofMinutes(5));
        assertThat(properties.maxAttempts()).isEqualTo(8);
        assertThat(properties.firstRetryAfter()).isEqualTo(Duration.ofSeconds(30));
        assertThat(properties.maxRetryAfter()).isEqualTo(Duration.ofMinutes(30));
        assertThat(properties.pauseAfterFailure()).isEqualTo(Duration.ofSeconds(30));
        assertThat(properties.backlogCheckInterval()).isEqualTo(Duration.ofSeconds(30));
        assertThat(properties.cleanup()).isEqualTo(new Cleanup(Duration.ofHours(1), Duration.ofDays(7), 1000));
    }

    @Test
    void retryAfterShouldDoubleAfterEachAttemptUpToMaximum() {
        EmailOutboxProperties properties =
                new EmailOutboxProperties(null, null, null, null, null, null, null, null, null);

        assertThat(properties.retryAfter(1)).isEqualTo(Duration.ofSeconds(30));
        assertThat(properties.retryAfter(2)).isEqualTo(Duration.ofMinutes(1));
        assertThat(properties.retryAfter(3)).isEqualTo(Duration.ofMinutes(2));
        assertThat(properties.retryAfter(6)).isEqualTo(Duration.ofMinutes(16));
        assertThat(properties.retryAfter(7)).isEqualTo(Duration.ofMinutes(30));
        assertThat(properties.retryAfter(1000)).isEqualTo(Duration.ofMinutes(30));
    }

    @Test
    void createWhenDurationsNotPositiveOrCountsBelowOneShouldThrowException() {
        assertThatThrownBy(() -> new EmailOutboxProperties(Duration.ZERO, null, null, null, null, null, null, null,
                null))
                .hasMessage("notification.email.outbox.interval must be positive");
        assertThatThrownBy(() -> new EmailOutboxProperties(null, 0, null, null, null, null, null, null, null))
                .hasMessage("notification.email.outbox.batch-size must be at least 1");
        assertThatThrownBy(() -> new EmailOutboxProperties(null, null, Duration.ofSeconds(-1), null, null, null, null,
                null, null))
                .hasMessage("notification.email.outbox.lease-for must be positive");
        assertThatThrownBy(() -> new EmailOutboxProperties(null, null, null, 0, null, null, null, null, null))
                .hasMessage("notification.email.outbox.max-attempts must be at least 1");
        assertThatThrownBy(() -> new EmailOutboxProperties(null, null, null, null, Duration.ZERO, null, null, null,
                null))
                .hasMessage("notification.email.outbox.first-retry-after must be positive");
        assertThatThrownBy(() -> new EmailOutboxProperties(null, null, null, null, null, null, Duration.ZERO, null,
                null))
                .hasMessage("notification.email.outbox.pause-after-failure must be positive");
        assertThatThrownBy(() -> new EmailOutboxProperties(null, null, null, null, null, null, null, Duration.ZERO,
                null))
                .hasMessage("notification.email.outbox.backlog-check-interval must be positive");
    }

    @Test
    void createWhenMaxRetryAfterIsShorterThanFirstShouldThrowException() {
        assertThatThrownBy(() -> new EmailOutboxProperties(null, null, null, null,
                Duration.ofMinutes(2), Duration.ofMinutes(1), null, null, null))
                .hasMessage("notification.email.outbox.max-retry-after must not be shorter than first-retry-after");
    }

    @Test
    void createCleanupWhenIntervalOrBatchSizeNotPositiveShouldThrowException() {
        assertThatThrownBy(() -> new Cleanup(Duration.ZERO, null, null))
                .hasMessage("notification.email.outbox.cleanup.interval must be positive");
        assertThatThrownBy(() -> new Cleanup(null, Duration.ofDays(-1), null))
                .hasMessage("notification.email.outbox.cleanup.keep-for must not be negative");
        assertThatThrownBy(() -> new Cleanup(null, null, 0))
                .hasMessage("notification.email.outbox.cleanup.batch-size must be at least 1");
    }
}