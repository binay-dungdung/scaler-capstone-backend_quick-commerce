package com.binaydungdung.quickcommerce.cart.services;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.Clock;
import java.time.Duration;

/**
 * Deletes carts nobody has changed for keepFor, so carts that customers left behind do not pile up. A customer who
 * comes back after that starts a new cart.
 *
 * <p>Every instance runs the job. Each batch is its own short transaction and skips carts that are being changed, so
 * instances share the work and a customer is never kept waiting. A failed batch only stops this run.
 */
public class CartCleanup {

    private static final Logger log = LoggerFactory.getLogger(CartCleanup.class);

    private final DefaultCartService carts;
    private final Duration keepFor;
    private final int batchSize;
    private final Clock clock;

    public CartCleanup(DefaultCartService carts, Duration keepFor, int batchSize, Clock clock) {
        this.carts = carts;
        this.keepFor = keepFor;
        this.batchSize = batchSize;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${cart.cleanup.interval:PT1H}", initialDelayString = "${cart.cleanup.interval:PT1H}")
    public void runOnSchedule() {
        int deleted = deleteOld();
        if (deleted > 0) {
            log.info("cart cleanup deleted carts={}", deleted);
        }
    }

    /** Deletes every cart not changed for keepFor and returns how many there were. */
    public int deleteOld() {
        int total = 0;
        int deleted;
        do {
            deleted = carts.deleteNotChangedSince(clock.instant().minus(keepFor), batchSize);
            total += deleted;
        } while (deleted == batchSize);
        return total;
    }
}