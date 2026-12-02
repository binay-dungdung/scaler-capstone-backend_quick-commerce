package com.binaydungdung.quickcommerce.identity.ratelimit;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Limits for the open auth endpoints. Per-IP limits slow down one machine trying many emails. Per-email limits slow
 * down many machines trying one account's password, and stop register and password reset from filling one person's
 * inbox.
 * pauseAfterFailure is how long the limiter skips Redis after an error.
 */
@ConfigurationProperties("identity.rate-limit")
public record RateLimitProperties(
    RateLimit loginPerIp, RateLimit loginPerEmail, RateLimit registerPerIp,
    RateLimit registerPerEmail, RateLimit refreshPerIp, RateLimit confirmRegistrationPerIp,
    RateLimit passwordResetPerIp, RateLimit passwordResetPerEmail, RateLimit confirmPasswordResetPerIp,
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
        pauseAfterFailure = pauseAfterFailure == null ? Duration.ofSeconds(5) : pauseAfterFailure;
        if (pauseAfterFailure.isNegative() || pauseAfterFailure.isZero()) {
            throw new IllegalArgumentException("identity.rate-limit.pause-after-failure must be positive");
        }
    }
}