package com.binaydungdung.quickcommerce.inventory.services;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Ends reservations whose hold ran out and gives their units back to the store, so stock held for an abandoned
 * checkout is sold again within one interval. Until the job ends a reservation it still counts as reserved, but it
 * can no longer be picked.
 *
 * <p>Every instance runs the job. Each batch is its own transaction and skips reservations another instance or a
 * release has locked, so instances share the work and a reservation is ended once. A failed batch only stops this run.
 * The counter inventory.reservations.expired counts the reservations ended here.
 */
public class ReservationExpiry {

    private static final Logger log = LoggerFactory.getLogger(ReservationExpiry.class);

    private final DefaultInventoryService inventory;
    private final int batchSize;
    private final Counter expiredCounter;

    public ReservationExpiry(DefaultInventoryService inventory, int batchSize, MeterRegistry meters) {
        this.inventory = inventory;
        this.batchSize = batchSize;
        this.expiredCounter = Counter.builder("inventory.reservations.expired")
                .description("Reservations whose hold ran out before the order was picked").register(meters);
    }

    @Scheduled(fixedDelayString = "${inventory.reservation-expiry.interval:PT30S}",
            initialDelayString = "${inventory.reservation-expiry.interval:PT30S}")
    public void runOnSchedule() {
        int expired = expireRunOut();
        if (expired > 0) {
            log.info("reservation expiry ended reservations={}", expired);
        }
    }

    /** Ends every reservation whose hold has run out and returns how many there were. */
    public int expireRunOut() {
        int total = 0;
        int expired;
        do {
            expired = inventory.expireRunOut(batchSize);
            expiredCounter.increment(expired);
            total += expired;
        } while (expired == batchSize);
        return total;
    }
}