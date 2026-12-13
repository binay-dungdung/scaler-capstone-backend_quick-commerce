package com.binaydungdung.quickcommerce.identity.ratelimit.configs;

import com.binaydungdung.quickcommerce.shared.ratelimit.RateLimit;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Limits for the open auth endpoints. Per-IP limits slow down one machine trying many emails. Per-email limits slow
 * down many machines trying one account's password, and stop register and password reset from filling one person's
 * inbox. The code limits count both OTP flows, logging in and adding a number, together: per-number limits keep one
 * phone from being flooded with SMS, which also costs money, and per-IP limits slow down one machine sending SMS to
 * many numbers.
 * pauseAfterFailure is how long the limiter skips Redis after an error.
 */
@ConfigurationProperties("identity.rate-limit")
public record RateLimitProperties(
    RateLimit loginPerIp, RateLimit loginPerEmail, RateLimit registerPerIp,
    RateLimit registerPerEmail, RateLimit refreshPerIp, RateLimit confirmRegistrationPerIp,
    RateLimit passwordResetPerIp, RateLimit passwordResetPerEmail, RateLimit confirmPasswordResetPerIp,
    RateLimit sendCodePerIp, RateLimit sendCodePerNumber, RateLimit checkCodePerIp, RateLimit checkCodePerNumber,
    Duration pauseAfterFailure
) {

    public RateLimitProperties {
        loginPerIp = loginPerIp == null ? new RateLimit(30, Duration.ofMinutes(1)) : loginPerIp;
        loginPerEmail = loginPerEmail == null ? new RateLimit(10, Duration.ofMinutes(15)) : loginPerEmail;
        registerPerIp = registerPerIp == null ? new RateLimit(20, Duration.ofHours(1)) : registerPerIp;
        registerPerEmail = registerPerEmail == null ? new RateLimit(5, Duration.ofHours(1)) : registerPerEmail;
        refreshPerIp = refreshPerIp == null ? new RateLimit(60, Duration.ofMinutes(1)) : refreshPerIp;
        confirmRegistrationPerIp = confirmRegistrationPerIp == null ? new RateLimit(20, Duration.ofHours(1)) : confirmRegistrationPerIp;
        passwordResetPerIp = passwordResetPerIp == null ? new RateLimit(20, Duration.ofHours(1)) : passwordResetPerIp;
        passwordResetPerEmail = passwordResetPerEmail == null ? new RateLimit(5, Duration.ofHours(1)) : passwordResetPerEmail;
        confirmPasswordResetPerIp = confirmPasswordResetPerIp == null ? new RateLimit(20, Duration.ofHours(1)) : confirmPasswordResetPerIp;
        sendCodePerIp = sendCodePerIp == null ? new RateLimit(20, Duration.ofHours(1)) : sendCodePerIp;
        sendCodePerNumber = sendCodePerNumber == null ? new RateLimit(5, Duration.ofHours(1)) : sendCodePerNumber;
        checkCodePerIp = checkCodePerIp == null ? new RateLimit(30, Duration.ofMinutes(15)) : checkCodePerIp;
        checkCodePerNumber = checkCodePerNumber == null
                ? new RateLimit(10, Duration.ofMinutes(15)) : checkCodePerNumber;
        pauseAfterFailure = pauseAfterFailure == null ? Duration.ofSeconds(5) : pauseAfterFailure;
        if (pauseAfterFailure.isNegative() || pauseAfterFailure.isZero()) {
            throw new IllegalArgumentException("identity.rate-limit.pause-after-failure must be positive");
        }
    }
}