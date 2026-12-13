package com.binaydungdung.quickcommerce.identity.otp.services;

import com.binaydungdung.quickcommerce.identity.otp.repositories.OtpCodeRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * Deletes codes that expired longer than keepFor ago, ended or not. Works like the password reset cleanup: every
 * instance runs it, each batch is its own transaction and skips rows another instance has locked.
 */
public class OtpCodeCleanup {

    private static final Logger log = LoggerFactory.getLogger(OtpCodeCleanup.class);

    private final OtpCodeRepository codes;
    private final Duration keepFor;
    private final int batchSize;
    private final Clock clock;

    public OtpCodeCleanup(OtpCodeRepository codes, Duration keepFor, int batchSize, Clock clock) {
        this.codes = codes;
        this.keepFor = keepFor;
        this.batchSize = batchSize;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${identity.otp.cleanup.interval:PT1H}",
            initialDelayString = "${identity.otp.cleanup.interval:PT1H}")
    public void runOnSchedule() {
        int deleted = deleteExpired();
        if (deleted > 0) {
            log.info("otp code cleanup deleted codes={}", deleted);
        }
    }

    public int deleteExpired() {
        Instant cutoff = clock.instant().minus(keepFor);
        int total = 0;
        int deleted;
        do {
            deleted = codes.deleteExpiredBefore(cutoff, batchSize);
            total += deleted;
        } while (deleted == batchSize);
        return total;
    }
}
