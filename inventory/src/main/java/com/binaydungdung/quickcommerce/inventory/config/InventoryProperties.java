package com.binaydungdung.quickcommerce.inventory.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * A product shows as FEW_LEFT to customers when at most fewLeftAt units are available. Every interval, the expiry job
 * ends reservations whose hold ran out and gives their units back, batchSize reservations per transaction.
 */
@ConfigurationProperties("inventory")
public record InventoryProperties(Integer fewLeftAt, ReservationExpiry reservationExpiry) {

    public InventoryProperties {
        fewLeftAt = fewLeftAt == null ? 5 : fewLeftAt;
        reservationExpiry = reservationExpiry == null ? new ReservationExpiry(null, null) : reservationExpiry;
        if (fewLeftAt < 0) {
            throw new IllegalArgumentException("inventory.few-left-at must not be negative");
        }
    }

    public record ReservationExpiry(Duration interval, Integer batchSize) {

        public ReservationExpiry {
            interval = interval == null ? Duration.ofSeconds(30) : interval;
            batchSize = batchSize == null ? 100 : batchSize;
            if (interval.isNegative() || interval.isZero()) {
                throw new IllegalArgumentException("inventory.reservation-expiry.interval must be positive");
            }
            if (batchSize < 1) {
                throw new IllegalArgumentException("inventory.reservation-expiry.batch-size must be at least 1");
            }
        }
    }
}