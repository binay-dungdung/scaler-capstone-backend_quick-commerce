package com.binaydungdung.quickcommerce.cart.configs;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/** Every interval, the cleanup deletes carts not changed for keepFor, batchSize carts per transaction. */
@ConfigurationProperties("cart")
public record CartProperties(Cleanup cleanup) {

    public CartProperties {
        cleanup = cleanup == null ? new Cleanup(null, null, null) : cleanup;
    }

    public record Cleanup(Duration interval, Duration keepFor, Integer batchSize) {

        public Cleanup {
            interval = interval == null ? Duration.ofHours(1) : interval;
            keepFor = keepFor == null ? Duration.ofDays(30) : keepFor;
            batchSize = batchSize == null ? 1000 : batchSize;
            if (interval.isNegative() || interval.isZero()) {
                throw new IllegalArgumentException("cart.cleanup.interval must be positive");
            }
            if (keepFor.compareTo(Duration.ofDays(1)) < 0) {
                throw new IllegalArgumentException("cart.cleanup.keep-for must be at least a day");
            }
            if (batchSize < 1) {
                throw new IllegalArgumentException("cart.cleanup.batch-size must be at least 1");
            }
        }
    }
}