package com.binaydungdung.quickcommerce.liveupdates.configs;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LiveUpdatesPropertiesTest {

    @Test
    void createWhenNothingIsSetShouldUseDefaults() {
        LiveUpdatesProperties properties = new LiveUpdatesProperties(null, null, null, null, null, null, null);

        assertThat(properties.heartbeatInterval()).isEqualTo(Duration.ofSeconds(15));
        assertThat(properties.maxStreamDuration()).isEqualTo(Duration.ofMinutes(30));
        assertThat(properties.maxStreams()).isEqualTo(5000);
        assertThat(properties.maxStreamsPerAccount()).isEqualTo(5);
        assertThat(properties.queueSize()).isEqualTo(100);
        assertThat(properties.senderThreads()).isEqualTo(8);
        assertThat(properties.reconnectDelay()).isEqualTo(Duration.ofSeconds(3));
    }

    @Test
    void createWhenValuesAreOutOfRangeShouldThrowException() {
        assertThatThrownBy(() -> new LiveUpdatesProperties(Duration.ofMillis(500), null, null, null, null, null, null))
                .hasMessageContaining("heartbeat-interval");
        assertThatThrownBy(() -> new LiveUpdatesProperties(null, Duration.ofSeconds(30), null, null, null, null, null))
                .hasMessageContaining("max-stream-duration");
        assertThatThrownBy(() -> new LiveUpdatesProperties(null, null, 0, null, null, null, null))
                .hasMessageContaining("max-streams");
        assertThatThrownBy(() -> new LiveUpdatesProperties(null, null, null, 0, null, null, null))
                .hasMessageContaining("max-streams-per-account");
        assertThatThrownBy(() -> new LiveUpdatesProperties(null, null, null, null, 9, null, null))
                .hasMessageContaining("queue-size");
        assertThatThrownBy(() -> new LiveUpdatesProperties(null, null, null, null, null, 0, null))
                .hasMessageContaining("sender-threads");
        assertThatThrownBy(() -> new LiveUpdatesProperties(null, null, null, null, null, null, Duration.ZERO))
                .hasMessageContaining("reconnect-delay");
    }

    @Test
    void streamPathShouldMatchTheThreeStreamsOnly() {
        assertThat(LiveUpdatesConfiguration.STREAM_PATH.matcher("/api/v1/orders/2b9d4c61/updates").matches()).isTrue();
        assertThat(LiveUpdatesConfiguration.STREAM_PATH.matcher("/api/v1/riders/me/updates").matches()).isTrue();
        assertThat(LiveUpdatesConfiguration.STREAM_PATH.matcher("/api/v1/admin/orders/updates").matches()).isTrue();
        assertThat(LiveUpdatesConfiguration.STREAM_PATH.matcher("/api/v1/orders/2b9d4c61/delivery").matches())
                .isFalse();
        assertThat(LiveUpdatesConfiguration.STREAM_PATH.matcher("/api/v1/orders").matches()).isFalse();
    }
}
