package com.binaydungdung.quickcommerce.identity.passwordreset.services;

import com.binaydungdung.quickcommerce.identity.passwordreset.repositories.PasswordResetRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * Deletes password resets that expired longer than keepFor ago, used or not. Works like the pending registration
 * cleanup: every instance runs it, each batch is its own transaction and skips rows another instance has locked.
 */
public class PasswordResetCleanup {

    private static final Logger log = LoggerFactory.getLogger(PasswordResetCleanup.class);

    private final PasswordResetRepository passwordResets;
    private final Duration keepFor;
    private final int batchSize;
    private final Clock clock;

    public PasswordResetCleanup(PasswordResetRepository passwordResets, Duration keepFor, int batchSize, Clock clock) {
        this.passwordResets = passwordResets;
        this.keepFor = keepFor;
        this.batchSize = batchSize;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${identity.password-reset.cleanup.interval:PT1H}",
            initialDelayString = "${identity.password-reset.cleanup.interval:PT1H}")
    public void runOnSchedule() {
        int deleted = deleteExpired();
        if (deleted > 0) {
            log.info("password reset cleanup deleted resets={}", deleted);
        }
    }

    public int deleteExpired() {
        Instant cutoff = clock.instant().minus(keepFor);
        int total = 0;
        int deleted;
        do {
            deleted = passwordResets.deleteExpiredBefore(cutoff, batchSize);
            total += deleted;
        } while (deleted == batchSize);
        return total;
    }
}