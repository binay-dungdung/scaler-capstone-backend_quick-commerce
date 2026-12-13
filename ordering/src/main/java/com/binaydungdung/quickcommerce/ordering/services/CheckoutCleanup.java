package com.binaydungdung.quickcommerce.ordering.services;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.Clock;
import java.time.Duration;

/**
 * Deletes checkouts created more than keepFor ago. By then every one has ended or its hold has run out, and an order
 * keeps its own copy of everything it took from its checkout.
 *
 * <p>Every instance runs the job. Each batch is its own short transaction and skips checkouts that a request is
 * working on, so instances share the work. A failed batch only stops this run.
 */
public class CheckoutCleanup {

    private static final Logger log = LoggerFactory.getLogger(CheckoutCleanup.class);

    private final DefaultCheckoutService checkouts;
    private final Duration keepFor;
    private final int batchSize;
    private final Clock clock;

    public CheckoutCleanup(DefaultCheckoutService checkouts, Duration keepFor, int batchSize, Clock clock) {
        this.checkouts = checkouts;
        this.keepFor = keepFor;
        this.batchSize = batchSize;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${ordering.checkout-cleanup.interval:PT1H}",
            initialDelayString = "${ordering.checkout-cleanup.interval:PT1H}")
    public void runOnSchedule() {
        int deleted = deleteOld();
        if (deleted > 0) {
            log.info("checkout cleanup deleted checkouts={}", deleted);
        }
    }

    /** Deletes every checkout created more than keepFor ago and returns how many there were. */
    public int deleteOld() {
        int total = 0;
        int deleted;
        do {
            deleted = checkouts.deleteCreatedBefore(clock.instant().minus(keepFor), batchSize);
            total += deleted;
        } while (deleted == batchSize);
        return total;
    }
}