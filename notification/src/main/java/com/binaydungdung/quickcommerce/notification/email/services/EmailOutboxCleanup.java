package com.binaydungdung.quickcommerce.notification.email.services;

import com.binaydungdung.quickcommerce.notification.email.repositories.OutboxEmailRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * Deletes emails the outbox gave up on longer than keepFor ago. Sent emails are deleted when they are sent, so these
 * are the only rows left behind. Works like the other cleanups: every instance runs it, each batch is its own
 * transaction and skips rows another instance has locked.
 */
public class EmailOutboxCleanup {

    private static final Logger log = LoggerFactory.getLogger(EmailOutboxCleanup.class);

    private final OutboxEmailRepository outbox;
    private final Duration keepFor;
    private final int batchSize;
    private final Clock clock;

    public EmailOutboxCleanup(OutboxEmailRepository outbox, Duration keepFor, int batchSize, Clock clock) {
        this.outbox = outbox;
        this.keepFor = keepFor;
        this.batchSize = batchSize;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${notification.email.outbox.cleanup.interval:PT1H}",
            initialDelayString = "${notification.email.outbox.cleanup.interval:PT1H}")
    public void runOnSchedule() {
        int deleted = deleteFailed();
        if (deleted > 0) {
            log.info("email outbox cleanup deleted emails={}", deleted);
        }
    }

    public int deleteFailed() {
        Instant cutoff = clock.instant().minus(keepFor);
        int total = 0;
        int deleted;
        do {
            deleted = outbox.deleteFailedBefore(cutoff, batchSize);
            total += deleted;
        } while (deleted == batchSize);
        return total;
    }
}