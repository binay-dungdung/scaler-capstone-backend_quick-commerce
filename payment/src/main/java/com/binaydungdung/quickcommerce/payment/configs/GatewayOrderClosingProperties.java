package com.binaydungdung.quickcommerce.payment.configs;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Every interval, the closing job closes the gateway orders of ended, unpaid payments, batchSize at a time, until none
 * is left. A gateway order that could not be closed is tried again on later runs until stopAfter has passed since its
 * payment ended; after that the job leaves it, and money captured on it still goes back to the customer as a refund.
 */
@ConfigurationProperties("payment.gateway-order-closing")
public record GatewayOrderClosingProperties(Duration interval, Integer batchSize, Duration stopAfter) {

    public GatewayOrderClosingProperties {
        interval = interval == null ? Duration.ofSeconds(30) : interval;
        batchSize = batchSize == null ? 100 : batchSize;
        stopAfter = stopAfter == null ? Duration.ofHours(24) : stopAfter;
        if (interval.isNegative() || interval.isZero()) {
            throw new IllegalArgumentException("payment.gateway-order-closing.interval must be positive");
        }
        if (batchSize < 1 || batchSize > 500) {
            throw new IllegalArgumentException("payment.gateway-order-closing.batch-size must be from 1 to 500");
        }
        if (stopAfter.compareTo(Duration.ofHours(1)) < 0 || stopAfter.compareTo(Duration.ofDays(7)) > 0) {
            throw new IllegalArgumentException(
                    "payment.gateway-order-closing.stop-after must be from an hour to 7 days");
        }
    }
}
