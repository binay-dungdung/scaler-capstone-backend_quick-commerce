package com.binaydungdung.quickcommerce.payment.configs;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Every interval, the event cleanup deletes the webhook events received more than keepFor ago, batchSize per
 * transaction. An event is kept so that a second delivery of it is recognised and ignored. Stripe stops sending an
 * event again after 3 days and Razorpay after 24 hours, so keepFor is at least 7 days: no gateway still sends an event
 * that old.
 */
@ConfigurationProperties("payment.gateway-event-cleanup")
public record GatewayEventCleanupProperties(Duration interval, Duration keepFor, Integer batchSize) {

    public GatewayEventCleanupProperties {
        interval = interval == null ? Duration.ofHours(1) : interval;
        keepFor = keepFor == null ? Duration.ofDays(30) : keepFor;
        batchSize = batchSize == null ? 1000 : batchSize;
        if (interval.isNegative() || interval.isZero()) {
            throw new IllegalArgumentException("payment.gateway-event-cleanup.interval must be positive");
        }
        if (keepFor.compareTo(Duration.ofDays(7)) < 0) {
            throw new IllegalArgumentException("payment.gateway-event-cleanup.keep-for must be at least 7 days");
        }
        if (batchSize < 1) {
            throw new IllegalArgumentException("payment.gateway-event-cleanup.batch-size must be at least 1");
        }
    }
}
