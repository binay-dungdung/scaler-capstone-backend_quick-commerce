package com.binaydungdung.quickcommerce.ordering.config;

import com.binaydungdung.quickcommerce.inventory.api.ReserveStockCommand;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * A checkout holds the cart's units for checkoutHoldFor, at most the hour the inventory allows. Every interval, the
 * cleanup deletes checkouts created more than keepFor ago, batchSize checkouts per transaction.
 */
@ConfigurationProperties("ordering")
public record OrderingProperties(Duration checkoutHoldFor, Cleanup checkoutCleanup) {

    public OrderingProperties {
        checkoutHoldFor = checkoutHoldFor == null ? Duration.ofMinutes(10) : checkoutHoldFor;
        checkoutCleanup = checkoutCleanup == null ? new Cleanup(null, null, null) : checkoutCleanup;
        if (checkoutHoldFor.isNegative() || checkoutHoldFor.isZero()
                || checkoutHoldFor.compareTo(ReserveStockCommand.MAX_HOLD) > 0) {
            throw new IllegalArgumentException("ordering.checkout-hold-for must be more than zero and at most "
                    + ReserveStockCommand.MAX_HOLD);
        }
    }

    public record Cleanup(Duration interval, Duration keepFor, Integer batchSize) {

        public Cleanup {
            interval = interval == null ? Duration.ofHours(1) : interval;
            keepFor = keepFor == null ? Duration.ofDays(1) : keepFor;
            batchSize = batchSize == null ? 1000 : batchSize;
            if (interval.isNegative() || interval.isZero()) {
                throw new IllegalArgumentException("ordering.checkout-cleanup.interval must be positive");
            }
            if (keepFor.compareTo(Duration.ofDays(1)) < 0) {
                throw new IllegalArgumentException("ordering.checkout-cleanup.keep-for must be at least a day");
            }
            if (batchSize < 1) {
                throw new IllegalArgumentException("ordering.checkout-cleanup.batch-size must be at least 1");
            }
        }
    }
}