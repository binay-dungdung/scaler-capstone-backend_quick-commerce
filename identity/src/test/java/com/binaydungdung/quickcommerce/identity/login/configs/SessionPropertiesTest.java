package com.binaydungdung.quickcommerce.identity.login.configs;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SessionPropertiesTest {

    @Test
    void unsetValuesFallBackToTenSessionsAnHourlyCleanupAndAWeekOfHistory() {
        SessionProperties properties = new SessionProperties(null, null);

        assertThat(properties.maxActivePerAccount()).isEqualTo(10);
        assertThat(properties.cleanup().interval()).isEqualTo(Duration.ofHours(1));
        assertThat(properties.cleanup().keepFor()).isEqualTo(Duration.ofDays(7));
        assertThat(properties.cleanup().batchSize()).isEqualTo(1000);
    }

    @Test
    void zeroSessionsPerAccountIsRejected() {
        assertThatThrownBy(() -> new SessionProperties(0, null))
                .hasMessage("identity.sessions.max-active-per-account must be at least 1");
    }

    @Test
    void aZeroIntervalIsRejected() {
        assertThatThrownBy(() -> new SessionProperties.Cleanup(Duration.ZERO, null, null))
                .hasMessage("identity.sessions.cleanup.interval must be positive");
    }

    @Test
    void aNegativeKeepForIsRejectedButZeroIsAllowed() {
        assertThatThrownBy(() -> new SessionProperties.Cleanup(null, Duration.ofDays(-1), null))
                .hasMessage("identity.sessions.cleanup.keep-for must not be negative");
        assertThat(new SessionProperties.Cleanup(null, Duration.ZERO, null).keepFor()).isZero();
    }

    @Test
    void anEmptyBatchIsRejected() {
        assertThatThrownBy(() -> new SessionProperties.Cleanup(null, null, 0))
                .hasMessage("identity.sessions.cleanup.batch-size must be at least 1");
    }
}