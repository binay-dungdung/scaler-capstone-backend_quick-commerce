package com.binaydungdung.quickcommerce.identity.passwordreset.configs;

import com.binaydungdung.quickcommerce.identity.passwordreset.configs.PasswordResetProperties.Cleanup;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PasswordResetPropertiesTest {

    @Test
    void createWhenUnsetShouldUseDefaults() {
        PasswordResetProperties properties = new PasswordResetProperties(null, null, null);

        assertThat(properties.linkUrl()).isEqualTo(URI.create("http://localhost:3000/password-reset"));
        assertThat(properties.linkValidFor()).isEqualTo(Duration.ofMinutes(30));
        assertThat(properties.cleanup()).isEqualTo(new Cleanup(Duration.ofHours(1), Duration.ofDays(7), 1000));
    }

    @Test
    void createWhenLinkUrlIsNotAbsoluteOrHasFragmentShouldThrowException() {
        assertThatThrownBy(() -> new PasswordResetProperties(URI.create("/password-reset"), null, null))
                .hasMessage("identity.password-reset.link-url must be an absolute http or https URL");
        assertThatThrownBy(() -> new PasswordResetProperties(URI.create("ftp://binaydungdung.example/x"), null, null))
                .hasMessage("identity.password-reset.link-url must be an absolute http or https URL");
        assertThatThrownBy(() -> new PasswordResetProperties(
                URI.create("https://app.binaydungdung.example/password-reset#done"), null, null))
                .hasMessage("identity.password-reset.link-url must not have a #fragment");
    }

    @Test
    void createWhenLinkValidForIsUnderAMinuteShouldThrowException() {
        assertThatThrownBy(() -> new PasswordResetProperties(null, Duration.ofSeconds(59), null))
                .hasMessage("identity.password-reset.link-valid-for must be at least 1 minute");
    }

    @Test
    void createCleanupWhenIntervalOrBatchSizeNotPositiveShouldThrowException() {
        assertThatThrownBy(() -> new Cleanup(Duration.ZERO, null, null))
                .hasMessage("identity.password-reset.cleanup.interval must be positive");
        assertThatThrownBy(() -> new Cleanup(null, Duration.ofDays(-1), null))
                .hasMessage("identity.password-reset.cleanup.keep-for must not be negative");
        assertThatThrownBy(() -> new Cleanup(null, null, 0))
                .hasMessage("identity.password-reset.cleanup.batch-size must be at least 1");
    }
}