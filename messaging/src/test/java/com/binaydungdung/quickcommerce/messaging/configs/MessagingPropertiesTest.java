package com.binaydungdung.quickcommerce.messaging.configs;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MessagingPropertiesTest {

    @Test
    void createWhenNothingIsSetShouldUseDefaults() {
        MessagingProperties properties = new MessagingProperties(null, null, null, null, null);

        assertThat(properties.outbox().interval()).isEqualTo(Duration.ofMillis(500));
        assertThat(properties.outbox().batchSize()).isEqualTo(100);
        assertThat(properties.outbox().sendTimeout()).isEqualTo(Duration.ofSeconds(10));
        assertThat(properties.outbox().leaseFor()).isEqualTo(Duration.ofSeconds(30));
        assertThat(properties.outbox().pauseAfterFailure()).isEqualTo(Duration.ofSeconds(5));
        assertThat(properties.outbox().cleanup().keepFor()).isEqualTo(Duration.ofDays(3));
        assertThat(properties.processedEvents().keepFor()).isEqualTo(Duration.ofDays(14));
        assertThat(properties.directSendTimeout()).isEqualTo(Duration.ofSeconds(2));
        assertThat(properties.topics().partitions()).isEqualTo(3);
        assertThat(properties.topics().replicas()).isEqualTo(1);
        assertThat(properties.retry().attempts()).isEqualTo(4);
        assertThat(properties.retry().firstDelay()).isEqualTo(Duration.ofSeconds(2));
        assertThat(properties.retry().multiplier()).isEqualTo(5.0);
        assertThat(properties.retry().maxDelay()).isEqualTo(Duration.ofMinutes(1));
    }

    @Test
    void createWhenLeaseIsShorterThanTwoSendsShouldThrowException() {
        assertThatThrownBy(() -> new MessagingProperties.Outbox(null, null, Duration.ofSeconds(10),
                Duration.ofSeconds(19), null, null, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("messaging.outbox.lease-for must be at least twice send-timeout");
    }

    @Test
    void createWhenValueIsOutOfRangeShouldThrowException() {
        assertThatThrownBy(() -> new MessagingProperties.Outbox(Duration.ZERO, null, null, null, null, null, null))
                .hasMessage("messaging.outbox.interval must be positive");
        assertThatThrownBy(() -> new MessagingProperties.Outbox(null, 0, null, null, null, null, null))
                .hasMessage("messaging.outbox.batch-size must be at least 1");
        assertThatThrownBy(() -> new MessagingProperties.Topics(0, null))
                .hasMessage("messaging.topics.partitions must be at least 1");
        assertThatThrownBy(() -> new MessagingProperties.Topics(null, 0))
                .hasMessage("messaging.topics.replicas must be at least 1");
        assertThatThrownBy(() -> new MessagingProperties.Retry(0, null, null, null))
                .hasMessage("messaging.retry.attempts must be at least 1");
        assertThatThrownBy(() -> new MessagingProperties.Retry(null, Duration.ofSeconds(5), null,
                Duration.ofSeconds(1)))
                .hasMessage("messaging.retry.max-delay must not be shorter than first-delay");
        assertThatThrownBy(() -> new MessagingProperties.ProcessedEvents(Duration.ZERO))
                .hasMessage("messaging.processed-events.keep-for must be positive");
    }
}
