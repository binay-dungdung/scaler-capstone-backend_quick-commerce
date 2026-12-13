package com.binaydungdung.quickcommerce.identity.otp.configs;

import com.binaydungdung.quickcommerce.shared.domain.phone.MobileNumber;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OtpPropertiesTest {

    private static final String SECRET = "otp-properties-test-secret-32-chars!";

    @Test
    void createWhenUnsetShouldUseDefaults() {
        OtpProperties properties = new OtpProperties(SECRET, null, null, null, null, null, null);

        assertThat(properties.validFor()).isEqualTo(Duration.ofMinutes(5));
        assertThat(properties.askAgainAfter()).isEqualTo(Duration.ofSeconds(30));
        assertThat(properties.maxWrongTries()).isEqualTo(5);
        assertThat(properties.maxPerHour()).isEqualTo(5);
        assertThat(properties.cleanup().interval()).isEqualTo(Duration.ofHours(1));
        assertThat(properties.cleanup().keepFor()).isEqualTo(Duration.ofDays(1));
        assertThat(properties.cleanup().batchSize()).isEqualTo(1000);
        assertThat(properties.countryCodes()).containsExactly("+91");
    }

    @Test
    void allowsShouldAcceptOnlyAllowedCountries() {
        OtpProperties properties = new OtpProperties(SECRET, null, null, null, null, null, List.of("+91", "+44"));

        assertThat(properties.allows(new MobileNumber("+919876543210"))).isTrue();
        assertThat(properties.allows(new MobileNumber("+447700900123"))).isTrue();
        assertThat(properties.allows(new MobileNumber("+14155550123"))).isFalse();
    }

    @Test
    void createWhenCountryCodeIsNotPlusAndOneToThreeDigitsShouldThrowException() {
        assertThatThrownBy(() -> new OtpProperties(SECRET, null, null, null, null, null, List.of("91")))
                .hasMessage("identity.otp.country-codes must each be + and 1 to 3 digits, such as +91, but were [91]");
        assertThatThrownBy(() -> new OtpProperties(SECRET, null, null, null, null, null, List.of("+9123")))
                .hasMessageStartingWith("identity.otp.country-codes must each be");
    }

    @Test
    void createWhenSecretIsMissingOrShortShouldThrowException() {
        assertThatThrownBy(() -> new OtpProperties(null, null, null, null, null, null, null))
                .hasMessage("identity.otp.secret (IDENTITY_OTP_SECRET) must be at least 32 characters");
        assertThatThrownBy(() -> new OtpProperties("too-short", null, null, null, null, null, null))
                .hasMessage("identity.otp.secret (IDENTITY_OTP_SECRET) must be at least 32 characters");
    }

    @Test
    void toStringShouldHideSecret() {
        assertThat(new OtpProperties(SECRET, null, null, null, null, null, null).toString()).doesNotContain(SECRET);
    }

    @Test
    void createWhenValidForOutsideOneToFifteenMinutesShouldThrowException() {
        assertThatThrownBy(() -> new OtpProperties(SECRET, Duration.ofSeconds(59), null, null, null, null, null))
                .hasMessage("identity.otp.valid-for must be between 1 and 15 minutes");
        assertThatThrownBy(() -> new OtpProperties(SECRET, Duration.ofMinutes(16), null, null, null, null, null))
                .hasMessage("identity.otp.valid-for must be between 1 and 15 minutes");
    }

    @Test
    void createWhenAskAgainAfterIsNotBeforeExpiryShouldThrowException() {
        assertThatThrownBy(() -> new OtpProperties(SECRET, Duration.ofMinutes(1), Duration.ofMinutes(1), null, null,
                null, null)).hasMessage("identity.otp.ask-again-after must be at least 0 and less than valid-for");
    }

    @Test
    void createWhenTriesOrHourlyLimitAreInvalidShouldThrowException() {
        assertThatThrownBy(() -> new OtpProperties(SECRET, null, null, 0, null, null, null))
                .hasMessage("identity.otp.max-wrong-tries must be between 1 and 10");
        assertThatThrownBy(() -> new OtpProperties(SECRET, null, null, 11, null, null, null))
                .hasMessage("identity.otp.max-wrong-tries must be between 1 and 10");
        assertThatThrownBy(() -> new OtpProperties(SECRET, null, null, null, 0, null, null))
                .hasMessage("identity.otp.max-per-hour must be at least 1");
    }

    @Test
    void createWhenKeepForIsUnderAnHourShouldThrowException() {
        assertThatThrownBy(() -> new OtpProperties.Cleanup(null, Duration.ofMinutes(59), null))
                .hasMessage("identity.otp.cleanup.keep-for must be at least 1 hour");
        assertThatThrownBy(() -> new OtpProperties.Cleanup(Duration.ZERO, null, null))
                .hasMessage("identity.otp.cleanup.interval must be positive");
        assertThatThrownBy(() -> new OtpProperties.Cleanup(null, null, 0))
                .hasMessage("identity.otp.cleanup.batch-size must be at least 1");
    }
}
