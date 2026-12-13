package com.binaydungdung.quickcommerce.identity.otp.configs;

import com.binaydungdung.quickcommerce.shared.domain.phone.MobileNumber;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.regex.Pattern;

/**
 * secret keys the hash of every code, so a copy of the table without it cannot be searched for codes; it must be at
 * least 32 characters, and the app does not start without it. A code works for validFor and stops working after
 * maxWrongTries wrong tries. A new code to a number goes out once askAgainAfter has passed since the last one to that
 * number, and there are at most maxPerHour in any hour: login codes per number, codes to add a number per account. Both
 * are checked in the database, so they hold when Redis, and with it the rate limiter, is down. Every interval, the cleanup deletes codes that expired
 * longer than keepFor ago, batchSize rows per transaction. keepFor is at least an hour, so the hourly count still sees
 * every code.
 *
 * <p>Codes go only to numbers that start with one of countryCodes (by default +91). Anyone can ask for a login code to
 * any number, so without this list someone could make the app send SMS to expensive foreign numbers they get paid
 * for. Country codes never start with another country code, so a prefix match is exact.
 */
@ConfigurationProperties("identity.otp")
public record OtpProperties(String secret, Duration validFor, Duration askAgainAfter, Integer maxWrongTries,
                            Integer maxPerHour, Cleanup cleanup, List<String> countryCodes) {

    static final int MIN_SECRET_LENGTH = 32;
    private static final Pattern COUNTRY_CODE = Pattern.compile("^\\+[1-9][0-9]{0,2}$");

    public OtpProperties {
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < MIN_SECRET_LENGTH) {
            throw new IllegalArgumentException(
                    "identity.otp.secret (IDENTITY_OTP_SECRET) must be at least " + MIN_SECRET_LENGTH + " characters");
        }
        validFor = validFor == null ? Duration.ofMinutes(5) : validFor;
        askAgainAfter = askAgainAfter == null ? Duration.ofSeconds(30) : askAgainAfter;
        maxWrongTries = maxWrongTries == null ? 5 : maxWrongTries;
        maxPerHour = maxPerHour == null ? 5 : maxPerHour;
        cleanup = cleanup == null ? new Cleanup(null, null, null) : cleanup;
        countryCodes = countryCodes == null || countryCodes.isEmpty() ? List.of("+91") : List.copyOf(countryCodes);
        if (validFor.toMinutes() < 1 || validFor.toMinutes() > 15) {
            throw new IllegalArgumentException("identity.otp.valid-for must be between 1 and 15 minutes");
        }
        if (askAgainAfter.isNegative() || askAgainAfter.compareTo(validFor) >= 0) {
            throw new IllegalArgumentException(
                    "identity.otp.ask-again-after must be at least 0 and less than valid-for");
        }
        if (maxWrongTries < 1 || maxWrongTries > 10) {
            throw new IllegalArgumentException("identity.otp.max-wrong-tries must be between 1 and 10");
        }
        if (maxPerHour < 1) {
            throw new IllegalArgumentException("identity.otp.max-per-hour must be at least 1");
        }
        if (!countryCodes.stream().allMatch(code -> COUNTRY_CODE.matcher(code).matches())) {
            throw new IllegalArgumentException(
                    "identity.otp.country-codes must each be + and 1 to 3 digits, such as +91, but were " + countryCodes);
        }
    }

    public boolean allows(MobileNumber number) {
        return countryCodes.stream().anyMatch(number.value()::startsWith);
    }

    /** Keeps the secret out of logs and actuator output. */
    @Override
    public String toString() {
        return ("OtpProperties[secret=****, validFor=%s, askAgainAfter=%s, maxWrongTries=%d, maxPerHour=%d, "
                + "cleanup=%s, countryCodes=%s]")
                .formatted(validFor, askAgainAfter, maxWrongTries, maxPerHour, cleanup, countryCodes);
    }

    public record Cleanup(Duration interval, Duration keepFor, Integer batchSize) {

        public Cleanup {
            interval = interval == null ? Duration.ofHours(1) : interval;
            keepFor = keepFor == null ? Duration.ofDays(1) : keepFor;
            batchSize = batchSize == null ? 1000 : batchSize;
            if (interval.isNegative() || interval.isZero()) {
                throw new IllegalArgumentException("identity.otp.cleanup.interval must be positive");
            }
            if (keepFor.compareTo(Duration.ofHours(1)) < 0) {
                throw new IllegalArgumentException("identity.otp.cleanup.keep-for must be at least 1 hour");
            }
            if (batchSize < 1) {
                throw new IllegalArgumentException("identity.otp.cleanup.batch-size must be at least 1");
            }
        }
    }
}
