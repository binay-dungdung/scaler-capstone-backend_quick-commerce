package com.binaydungdung.quickcommerce.notification.email.configs;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Every interval, the sender claims up to batchSize due emails and sends them, and repeats while it finds full
 * batches. A claimed email is left alone by other senders for leaseFor, which must be longer than sending a whole batch
 * takes. A failed send is tried again after firstRetryAfter, then after twice as long each time up to maxRetryAfter,
 * and the outbox gives up after maxAttempts. When the email provider cannot be reached, or drops the connection or
 * refuses our sender address, the emails not tried yet go back to the outbox and the sender waits pauseAfterFailure
 * before it claims more. Every backlogCheckInterval, each instance reads how many emails are waiting and how long the
 * oldest has waited, for the metrics. Every cleanup interval, emails given up on longer than keepFor ago are deleted,
 * batchSize rows per transaction.
 */
@ConfigurationProperties("notification.email.outbox")
public record EmailOutboxProperties(
    Duration interval,
    Integer batchSize,
    Duration leaseFor,
    Integer maxAttempts,
    Duration firstRetryAfter,
    Duration maxRetryAfter,
    Duration pauseAfterFailure,
    Duration backlogCheckInterval,
    Cleanup cleanup
) {

    public EmailOutboxProperties {
        interval = interval == null ? Duration.ofSeconds(2) : interval;
        batchSize = batchSize == null ? 20 : batchSize;
        leaseFor = leaseFor == null ? Duration.ofMinutes(5) : leaseFor;
        maxAttempts = maxAttempts == null ? 8 : maxAttempts;
        firstRetryAfter = firstRetryAfter == null ? Duration.ofSeconds(30) : firstRetryAfter;
        maxRetryAfter = maxRetryAfter == null ? Duration.ofMinutes(30) : maxRetryAfter;
        pauseAfterFailure = pauseAfterFailure == null ? Duration.ofSeconds(30) : pauseAfterFailure;
        backlogCheckInterval = backlogCheckInterval == null ? Duration.ofSeconds(30) : backlogCheckInterval;
        cleanup = cleanup == null ? new Cleanup(null, null, null) : cleanup;
        requirePositive(interval, "interval");
        requirePositive(leaseFor, "lease-for");
        requirePositive(firstRetryAfter, "first-retry-after");
        requirePositive(pauseAfterFailure, "pause-after-failure");
        requirePositive(backlogCheckInterval, "backlog-check-interval");
        if (batchSize < 1) {
            throw new IllegalArgumentException("notification.email.outbox.batch-size must be at least 1");
        }
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("notification.email.outbox.max-attempts must be at least 1");
        }
        if (maxRetryAfter.compareTo(firstRetryAfter) < 0) {
            throw new IllegalArgumentException(
                    "notification.email.outbox.max-retry-after must not be shorter than first-retry-after");
        }
    }

    /** How long to wait after the given failed attempt, counting from 1. */
    public Duration retryAfter(int failedAttempt) {
        Duration delay = firstRetryAfter;
        for (int i = 1; i < failedAttempt && delay.compareTo(maxRetryAfter) < 0; i++) {
            delay = delay.multipliedBy(2);
        }
        return delay.compareTo(maxRetryAfter) > 0 ? maxRetryAfter : delay;
    }

    private static void requirePositive(Duration value, String name) {
        if (value.isNegative() || value.isZero()) {
            throw new IllegalArgumentException("notification.email.outbox." + name + " must be positive");
        }
    }

    public record Cleanup(Duration interval, Duration keepFor, Integer batchSize) {

        public Cleanup {
            interval = interval == null ? Duration.ofHours(1) : interval;
            keepFor = keepFor == null ? Duration.ofDays(7) : keepFor;
            batchSize = batchSize == null ? 1000 : batchSize;
            if (interval.isNegative() || interval.isZero()) {
                throw new IllegalArgumentException("notification.email.outbox.cleanup.interval must be positive");
            }
            if (keepFor.isNegative()) {
                throw new IllegalArgumentException("notification.email.outbox.cleanup.keep-for must not be negative");
            }
            if (batchSize < 1) {
                throw new IllegalArgumentException("notification.email.outbox.cleanup.batch-size must be at least 1");
            }
        }
    }
}