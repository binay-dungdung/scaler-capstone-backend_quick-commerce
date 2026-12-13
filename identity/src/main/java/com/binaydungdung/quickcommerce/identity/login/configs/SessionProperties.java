package com.binaydungdung.quickcommerce.identity.login.configs;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * maxActivePerAccount is how many devices one account can be logged in on at once. A new login past the cap ends the
 * session that was used least recently. Every interval, the cleanup deletes sessions and refresh tokens that have been
 * unusable for longer than keepFor, batchSize rows per transaction.
 */
@ConfigurationProperties("identity.sessions")
public record SessionProperties(Integer maxActivePerAccount, Cleanup cleanup) {

    public SessionProperties {
        maxActivePerAccount = maxActivePerAccount == null ? 10 : maxActivePerAccount;
        cleanup = cleanup == null ? new Cleanup(null, null, null) : cleanup;
        if (maxActivePerAccount < 1) {
            throw new IllegalArgumentException("identity.sessions.max-active-per-account must be at least 1");
        }
    }

    public record Cleanup(Duration interval, Duration keepFor, Integer batchSize) {

        public Cleanup {
            interval = interval == null ? Duration.ofHours(1) : interval;
            keepFor = keepFor == null ? Duration.ofDays(7) : keepFor;
            batchSize = batchSize == null ? 1000 : batchSize;
            if (interval.isNegative() || interval.isZero()) {
                throw new IllegalArgumentException("identity.sessions.cleanup.interval must be positive");
            }
            if (keepFor.isNegative()) {
                throw new IllegalArgumentException("identity.sessions.cleanup.keep-for must not be negative");
            }
            if (batchSize < 1) {
                throw new IllegalArgumentException("identity.sessions.cleanup.batch-size must be at least 1");
            }
        }
    }
}