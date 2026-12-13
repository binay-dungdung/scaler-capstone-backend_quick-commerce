package com.binaydungdung.quickcommerce.payment.services;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.Clock;
import java.time.Duration;

/**
 * Deletes the webhook events received more than keepFor ago. They are kept only to ignore a second delivery of the
 * same event, and by then no gateway sends them again. What an event did stays on its payment or refund.
 *
 * <p>Every instance runs the job. Each batch is its own short transaction and skips events that a webhook is
 * recording, so instances share the work. A failed batch only stops this run.
 */
public class GatewayEventCleanup {

    private static final Logger log = LoggerFactory.getLogger(GatewayEventCleanup.class);

    private final DefaultPaymentService payments;
    private final Duration keepFor;
    private final int batchSize;
    private final Clock clock;

    public GatewayEventCleanup(DefaultPaymentService payments, Duration keepFor, int batchSize, Clock clock) {
        this.payments = payments;
        this.keepFor = keepFor;
        this.batchSize = batchSize;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${payment.gateway-event-cleanup.interval:PT1H}",
            initialDelayString = "${payment.gateway-event-cleanup.interval:PT1H}")
    public void runOnSchedule() {
        int deleted = deleteOld();
        if (deleted > 0) {
            log.info("gateway event cleanup deleted events={}", deleted);
        }
    }

    /** Deletes every event received more than keepFor ago and returns how many there were. */
    public int deleteOld() {
        int total = 0;
        int deleted;
        do {
            deleted = payments.deleteEventsReceivedBefore(clock.instant().minus(keepFor), batchSize);
            total += deleted;
        } while (deleted == batchSize);
        return total;
    }
}
