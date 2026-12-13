package com.binaydungdung.quickcommerce.identity.login.configs;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * activeTtl caps how long a session can stay usable if its "ended" write to Redis is lost. pauseAfterFailure is how
 * long the cache skips Redis after an error.
 */
@ConfigurationProperties("identity.session-cache")
public record SessionCacheProperties(Duration activeTtl, Duration pauseAfterFailure) {

    public SessionCacheProperties {
        activeTtl = activeTtl == null ? Duration.ofMinutes(1) : activeTtl;
        pauseAfterFailure = pauseAfterFailure == null ? Duration.ofSeconds(5) : pauseAfterFailure;
        requirePositive(activeTtl, "active-ttl");
        requirePositive(pauseAfterFailure, "pause-after-failure");
    }

    private static void requirePositive(Duration value, String name) {
        if (value.isNegative() || value.isZero()) {
            throw new IllegalArgumentException("identity.session-cache." + name + " must be positive");
        }
    }
}