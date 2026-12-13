package com.binaydungdung.quickcommerce.inventory.services;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.Clock;
import java.time.Duration;

/**
 * Deletes reservations that were picked, released or expired more than keepFor ago. Their units have long left the
 * store or gone back to it, and the stock movements keep the reservation's id and every unit it moved.
 *
 * <p>Every instance runs the job. Each batch is its own short transaction and skips reservations that a request is
 * working on, so instances share the work. A failed batch only stops this run.
 */
public class EndedReservationCleanup {

    private static final Logger log = LoggerFactory.getLogger(EndedReservationCleanup.class);

    private final DefaultInventoryService inventory;
    private final Duration keepFor;
    private final int batchSize;
    private final Clock clock;

    public EndedReservationCleanup(DefaultInventoryService inventory, Duration keepFor, int batchSize, Clock clock) {
        this.inventory = inventory;
        this.keepFor = keepFor;
        this.batchSize = batchSize;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${inventory.reservation-cleanup.interval:PT1H}",
            initialDelayString = "${inventory.reservation-cleanup.interval:PT1H}")
    public void runOnSchedule() {
        int deleted = deleteOld();
        if (deleted > 0) {
            log.info("reservation cleanup deleted reservations={}", deleted);
        }
    }

    /** Deletes every reservation that ended more than keepFor ago and returns how many there were. */
    public int deleteOld() {
        int total = 0;
        int deleted;
        do {
            deleted = inventory.deleteEndedBefore(clock.instant().minus(keepFor), batchSize);
            total += deleted;
        } while (deleted == batchSize);
        return total;
    }
}
