package com.binaydungdung.quickcommerce.inventory.configs;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * A product shows as FEW_LEFT to customers when at most fewLeftAt units are available. Every interval, the expiry job
 * ends reservations whose hold ran out and gives their units back, batchSize reservations per transaction. Every
 * interval, the reservation cleanup deletes reservations that ended more than keepFor ago, batchSize per transaction.
 */
@ConfigurationProperties("inventory")
public record InventoryProperties(Integer fewLeftAt, ReservationExpiry reservationExpiry,
                                  ReservationCleanup reservationCleanup) {

    public InventoryProperties {
        fewLeftAt = fewLeftAt == null ? 5 : fewLeftAt;
        reservationExpiry = reservationExpiry == null ? new ReservationExpiry(null, null) : reservationExpiry;
        reservationCleanup = reservationCleanup == null ? new ReservationCleanup(null, null, null)
                : reservationCleanup;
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

    /**
     * keepFor is at least a day: a checkout lives a day, and nothing reads a reservation once its checkout is gone
     * and it has ended.
     */
    public record ReservationCleanup(Duration interval, Duration keepFor, Integer batchSize) {

        public ReservationCleanup {
            interval = interval == null ? Duration.ofHours(1) : interval;
            keepFor = keepFor == null ? Duration.ofDays(7) : keepFor;
            batchSize = batchSize == null ? 1000 : batchSize;
            if (interval.isNegative() || interval.isZero()) {
                throw new IllegalArgumentException("inventory.reservation-cleanup.interval must be positive");
            }
            if (keepFor.compareTo(Duration.ofDays(1)) < 0) {
                throw new IllegalArgumentException("inventory.reservation-cleanup.keep-for must be at least a day");
            }
            if (batchSize < 1) {
                throw new IllegalArgumentException("inventory.reservation-cleanup.batch-size must be at least 1");
            }
        }
    }
}