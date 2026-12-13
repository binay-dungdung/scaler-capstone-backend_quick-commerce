package com.binaydungdung.quickcommerce.identity.registration.configs;

import com.binaydungdung.quickcommerce.identity.registration.configs.RegistrationProperties.Cleanup;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RegistrationPropertiesTest {

    @Test
    void createWhenUnsetShouldUseDefaults() {
        RegistrationProperties properties = new RegistrationProperties(null, null, null);

        assertThat(properties.linkUrl()).isEqualTo(URI.create("http://localhost:3000/register/confirm"));
        assertThat(properties.linkValidFor()).isEqualTo(Duration.ofHours(24));
        assertThat(properties.cleanup()).isEqualTo(new Cleanup(Duration.ofHours(1), Duration.ofDays(7), 1000));
    }

    @Test
    void createWhenLinkUrlIsNotAbsoluteOrHasFragmentShouldThrowException() {
        assertThatThrownBy(() -> new RegistrationProperties(URI.create("/register/confirm"), null, null))
                .hasMessage("identity.registration.link-url must be an absolute http or https URL");
        assertThatThrownBy(() -> new RegistrationProperties(URI.create("ftp://binaydungdung.example/x"), null, null))
                .hasMessage("identity.registration.link-url must be an absolute http or https URL");
        assertThatThrownBy(() -> new RegistrationProperties(
                URI.create("https://app.binaydungdung.example/register#done"), null, null))
                .hasMessage("identity.registration.link-url must not have a #fragment");
    }

    @Test
    void createWhenLinkValidForIsUnderAMinuteShouldThrowException() {
        assertThatThrownBy(() -> new RegistrationProperties(null, Duration.ofSeconds(59), null))
                .hasMessage("identity.registration.link-valid-for must be at least 1 minute");
    }

    @Test
    void createCleanupWhenIntervalOrBatchSizeNotPositiveShouldThrowException() {
        assertThatThrownBy(() -> new Cleanup(Duration.ZERO, null, null))
                .hasMessage("identity.registration.cleanup.interval must be positive");
        assertThatThrownBy(() -> new Cleanup(null, Duration.ofDays(-1), null))
                .hasMessage("identity.registration.cleanup.keep-for must not be negative");
        assertThatThrownBy(() -> new Cleanup(null, null, 0))
                .hasMessage("identity.registration.cleanup.batch-size must be at least 1");
    }
}