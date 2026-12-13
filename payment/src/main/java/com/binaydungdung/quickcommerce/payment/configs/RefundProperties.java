package com.binaydungdung.quickcommerce.payment.configs;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Every interval, the refund job claims up to batchSize refunds at a time that are due, until none is left. A claimed
 * refund is the claiming instance's for leaseFor; that has to be longer than a gateway call can take, so it is at
 * least a minute. A call that gets no answer is tried again after firstRetryAfter, then after twice as long each time,
 * up to maxRetryAfter. A refund the gateway took is asked about every checkEvery in case its webhook does not come.
 */
@ConfigurationProperties("payment.refunds")
public record RefundProperties(Duration interval, Integer batchSize, Duration leaseFor, Duration firstRetryAfter,
                               Duration maxRetryAfter, Duration checkEvery) {

    public RefundProperties {
        interval = interval == null ? Duration.ofSeconds(30) : interval;
        batchSize = batchSize == null ? 50 : batchSize;
        leaseFor = leaseFor == null ? Duration.ofMinutes(2) : leaseFor;
        firstRetryAfter = firstRetryAfter == null ? Duration.ofSeconds(30) : firstRetryAfter;
        maxRetryAfter = maxRetryAfter == null ? Duration.ofHours(1) : maxRetryAfter;
        checkEvery = checkEvery == null ? Duration.ofHours(6) : checkEvery;
        if (interval.isNegative() || interval.isZero()) {
            throw new IllegalArgumentException("payment.refunds.interval must be positive");
        }
        if (batchSize < 1 || batchSize > 500) {
            throw new IllegalArgumentException("payment.refunds.batch-size must be from 1 to 500");
        }
        if (leaseFor.compareTo(Duration.ofMinutes(1)) < 0) {
            throw new IllegalArgumentException("payment.refunds.lease-for must be at least a minute");
        }
        if (firstRetryAfter.isNegative() || firstRetryAfter.isZero()) {
            throw new IllegalArgumentException("payment.refunds.first-retry-after must be positive");
        }
        if (maxRetryAfter.compareTo(firstRetryAfter) < 0) {
            throw new IllegalArgumentException(
                    "payment.refunds.max-retry-after must be at least payment.refunds.first-retry-after");
        }
        if (checkEvery.compareTo(Duration.ofMinutes(5)) < 0) {
            throw new IllegalArgumentException("payment.refunds.check-every must be at least 5 minutes");
        }
    }

    /** How long to wait after the given number of calls that got no answer, doubling each time up to the most. */
    public Duration retryAfter(int failedCalls) {
        Duration wait = firstRetryAfter;
        for (int i = 1; i < failedCalls && wait.compareTo(maxRetryAfter) < 0; i++) {
            wait = wait.multipliedBy(2);
        }
        return wait.compareTo(maxRetryAfter) > 0 ? maxRetryAfter : wait;
    }
}
