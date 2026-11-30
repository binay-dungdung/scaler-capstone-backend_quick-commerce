package com.binaydungdung.quickcommerce.identity.ratelimit;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Limits for the open auth endpoints. Per-IP limits slow down one machine trying many emails. Per-email limits slow
 * down many machines trying one account's password, and stop register from filling one person's inbox.
 * pauseAfterFailure is how long the limiter skips Redis after an error.
 */
@ConfigurationProperties("identity.rate-limit")
public record RateLimitProperties(
    RateLimit loginPerIp, RateLimit loginPerEmail, RateLimit registerPerIp,
    RateLimit registerPerEmail, RateLimit refreshPerIp, RateLimit confirmRegistrationPerIp, Duration pauseAfterFailure
) {

    public RateLimitProperties {
        loginPerIp = loginPerIp == null ? new RateLimit(30, Duration.ofMinutes(1)) : loginPerIp;
        loginPerEmail = loginPerEmail == null ? new RateLimit(10, Duration.ofMinutes(15)) : loginPerEmail;
        registerPerIp = registerPerIp == null ? new RateLimit(20, Duration.ofHours(1)) : registerPerIp;
        registerPerEmail = registerPerEmail == null ? new RateLimit(5, Duration.ofHours(1)) : registerPerEmail;
        refreshPerIp = refreshPerIp == null ? new RateLimit(60, Duration.ofMinutes(1)) : refreshPerIp;
        confirmRegistrationPerIp = confirmRegistrationPerIp == null ? new RateLimit(20, Duration.ofHours(1)) : confirmRegistrationPerIp;
        pauseAfterFailure = pauseAfterFailure == null ? Duration.ofSeconds(5) : pauseAfterFailure;
        if (pauseAfterFailure.isNegative() || pauseAfterFailure.isZero()) {
            throw new IllegalArgumentException("identity.rate-limit.pause-after-failure must be positive");
        }
    }
}