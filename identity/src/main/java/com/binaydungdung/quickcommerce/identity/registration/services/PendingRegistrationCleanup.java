package com.binaydungdung.quickcommerce.identity.registration.services;

import com.binaydungdung.quickcommerce.identity.registration.repositories.PendingRegistrationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * Deletes pending registrations that expired longer than keepFor ago, confirmed or not, so the table does not grow
 * with every register request. Works like the session cleanup: every instance runs it, each batch is its own
 * transaction and skips rows another instance has locked.
 */
public class PendingRegistrationCleanup {

    private static final Logger log = LoggerFactory.getLogger(PendingRegistrationCleanup.class);

    private final PendingRegistrationRepository pendingRegistrations;
    private final Duration keepFor;
    private final int batchSize;
    private final Clock clock;

    public PendingRegistrationCleanup(PendingRegistrationRepository pendingRegistrations, Duration keepFor,
                                      int batchSize, Clock clock) {
        this.pendingRegistrations = pendingRegistrations;
        this.keepFor = keepFor;
        this.batchSize = batchSize;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${identity.registration.cleanup.interval:PT1H}",
            initialDelayString = "${identity.registration.cleanup.interval:PT1H}")
    public void runOnSchedule() {
        int deleted = deleteExpired();
        if (deleted > 0) {
            log.info("pending registration cleanup deleted registrations={}", deleted);
        }
    }

    public int deleteExpired() {
        Instant cutoff = clock.instant().minus(keepFor);
        int total = 0;
        int deleted;
        do {
            deleted = pendingRegistrations.deleteExpiredBefore(cutoff, batchSize);
            total += deleted;
        } while (deleted == batchSize);
        return total;
    }
}