package com.binaydungdung.quickcommerce.identity.login.configs;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SessionCachePropertiesTest {

    @Test
    void createWhenUnsetShouldUseOneMinuteAndFiveSeconds() {
        SessionCacheProperties properties = new SessionCacheProperties(null, null);

        assertThat(properties.activeTtl()).isEqualTo(Duration.ofMinutes(1));
        assertThat(properties.pauseAfterFailure()).isEqualTo(Duration.ofSeconds(5));
    }

    @Test
    void createWhenActiveTtlIsZeroShouldThrowException() {
        assertThatThrownBy(() -> new SessionCacheProperties(Duration.ZERO, null))
                .hasMessage("identity.session-cache.active-ttl must be positive");
    }

    @Test
    void createWhenPauseIsNegativeShouldThrowException() {
        assertThatThrownBy(() -> new SessionCacheProperties(null, Duration.ofSeconds(-1)))
                .hasMessage("identity.session-cache.pause-after-failure must be positive");
    }
}