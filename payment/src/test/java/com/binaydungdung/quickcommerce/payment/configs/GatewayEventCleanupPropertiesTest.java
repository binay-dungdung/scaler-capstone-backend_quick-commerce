package com.binaydungdung.quickcommerce.payment.configs;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GatewayEventCleanupPropertiesTest {

    @Test
    void createWhenUnsetShouldUseDefaults() {
        GatewayEventCleanupProperties properties = new GatewayEventCleanupProperties(null, null, null);

        assertThat(properties.interval()).isEqualTo(Duration.ofHours(1));
        assertThat(properties.keepFor()).isEqualTo(Duration.ofDays(30));
        assertThat(properties.batchSize()).isEqualTo(1000);
    }

    @Test
    void createWhenKeepForIsUnderAWeekShouldThrowException() {
        assertThat(new GatewayEventCleanupProperties(null, Duration.ofDays(7), null).keepFor())
                .isEqualTo(Duration.ofDays(7));
        assertThatThrownBy(() -> new GatewayEventCleanupProperties(null, Duration.ofDays(6), null))
                .hasMessage("payment.gateway-event-cleanup.keep-for must be at least 7 days");
    }

    @Test
    void createWhenValuesAreInvalidShouldThrowException() {
        assertThatThrownBy(() -> new GatewayEventCleanupProperties(Duration.ZERO, null, null))
                .hasMessage("payment.gateway-event-cleanup.interval must be positive");
        assertThatThrownBy(() -> new GatewayEventCleanupProperties(null, null, 0))
                .hasMessage("payment.gateway-event-cleanup.batch-size must be at least 1");
    }
}
