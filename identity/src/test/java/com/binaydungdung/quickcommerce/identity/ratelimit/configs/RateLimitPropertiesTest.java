package com.binaydungdung.quickcommerce.identity.ratelimit.configs;

import com.binaydungdung.quickcommerce.shared.ratelimit.RateLimit;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RateLimitPropertiesTest {

    @Test
    void createWhenUnsetShouldUseDefaults() {
        RateLimitProperties properties = new RateLimitProperties(null, null, null, null, null, null, null, null, null,
            null, null, null, null, null);

        assertThat(properties.loginPerIp()).isEqualTo(new RateLimit(30, Duration.ofMinutes(1)));
        assertThat(properties.loginPerEmail()).isEqualTo(new RateLimit(10, Duration.ofMinutes(15)));
        assertThat(properties.registerPerIp()).isEqualTo(new RateLimit(20, Duration.ofHours(1)));
        assertThat(properties.registerPerEmail()).isEqualTo(new RateLimit(5, Duration.ofHours(1)));
        assertThat(properties.refreshPerIp()).isEqualTo(new RateLimit(60, Duration.ofMinutes(1)));
        assertThat(properties.confirmRegistrationPerIp()).isEqualTo(new RateLimit(20, Duration.ofHours(1)));
        assertThat(properties.passwordResetPerIp()).isEqualTo(new RateLimit(20, Duration.ofHours(1)));
        assertThat(properties.passwordResetPerEmail()).isEqualTo(new RateLimit(5, Duration.ofHours(1)));
        assertThat(properties.confirmPasswordResetPerIp()).isEqualTo(new RateLimit(20, Duration.ofHours(1)));
        assertThat(properties.sendCodePerIp()).isEqualTo(new RateLimit(20, Duration.ofHours(1)));
        assertThat(properties.sendCodePerNumber()).isEqualTo(new RateLimit(5, Duration.ofHours(1)));
        assertThat(properties.checkCodePerIp()).isEqualTo(new RateLimit(30, Duration.ofMinutes(15)));
        assertThat(properties.checkCodePerNumber()).isEqualTo(new RateLimit(10, Duration.ofMinutes(15)));
        assertThat(properties.pauseAfterFailure()).isEqualTo(Duration.ofSeconds(5));
    }

    @Test
    void createWhenPauseIsZeroShouldThrowException() {
        assertThatThrownBy(() -> new RateLimitProperties(null, null, null, null, null, null, null, null, null,
                null, null, null, null, Duration.ZERO))
                .hasMessage("identity.rate-limit.pause-after-failure must be positive");
    }

    @Test
    void createRateLimitWhenNoRequestsOrPeriodShouldThrowException() {
        assertThatThrownBy(() -> new RateLimit(0, Duration.ofMinutes(1)))
                .hasMessage("requests must be at least 1");
        assertThatThrownBy(() -> new RateLimit(10, null))
                .hasMessage("period must not be null");
        assertThatThrownBy(() -> new RateLimit(10, Duration.ZERO))
                .hasMessage("period must be at least 1 ms");
    }
}