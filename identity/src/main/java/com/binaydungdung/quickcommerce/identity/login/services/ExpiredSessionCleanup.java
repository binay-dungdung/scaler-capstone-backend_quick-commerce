package com.binaydungdung.quickcommerce.identity.login.services;

import com.binaydungdung.quickcommerce.identity.login.configs.SessionProperties;
import com.binaydungdung.quickcommerce.identity.login.repositories.RefreshTokenRepository;
import com.binaydungdung.quickcommerce.identity.login.repositories.SessionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.function.IntSupplier;

/**
 * Deletes sessions and refresh tokens that can no longer be used, so the tables do not grow with every login and
 * every refresh. A row is kept for keepFor after it stopped being usable, for looking into incidents.
 *
 * <p>Every instance runs the job. Each batch is its own short transaction and skips rows another instance has locked,
 * so instances share the work instead of waiting on each other, and a failed batch only stops this run.
 */
public class ExpiredSessionCleanup {

    private static final Logger log = LoggerFactory.getLogger(ExpiredSessionCleanup.class);

    private final SessionRepository sessions;
    private final RefreshTokenRepository refreshTokens;
    private final Duration keepFor;
    private final int batchSize;
    private final Clock clock;

    public ExpiredSessionCleanup(SessionRepository sessions, RefreshTokenRepository refreshTokens, Duration keepFor,
                                 int batchSize, Clock clock) {
        this.sessions = sessions;
        this.refreshTokens = refreshTokens;
        this.keepFor = keepFor;
        this.batchSize = batchSize;
        this.clock = clock;
    }

    /**
     * The scheduler reads the same property that SessionProperties checks at startup. The first run starts one
     * interval after startup, and each later run one interval after the previous one finished.
     */
    @Scheduled(fixedDelayString = "${identity.sessions.cleanup.interval:PT1H}",
            initialDelayString = "${identity.sessions.cleanup.interval:PT1H}")
    public void runOnSchedule() {
        Deleted deleted = deleteExpired();
        if (deleted.sessions() > 0 || deleted.refreshTokens() > 0) {
            log.info("session cleanup deleted sessions={} refreshTokens={}", deleted.sessions(),
                    deleted.refreshTokens());
        }
    }

    /**
     * Sessions go first, and their refresh tokens go with them (ON DELETE CASCADE). What is left are the expired
     * tokens of sessions that are still in use, mostly tokens that were already replaced by a refresh.
     */
    public Deleted deleteExpired() {
        Instant cutoff = clock.instant().minus(keepFor);
        int deletedSessions = deleteInBatches(() -> sessions.deleteEndedBefore(cutoff, batchSize))
                + deleteInBatches(() -> sessions.deleteExpiredBefore(cutoff, batchSize));
        int deletedTokens = deleteInBatches(() -> refreshTokens.deleteExpiredBefore(cutoff, batchSize));
        return new Deleted(deletedSessions, deletedTokens);
    }

    private int deleteInBatches(IntSupplier batch) {
        int total = 0;
        int deleted;
        do {
            deleted = batch.getAsInt();
            total += deleted;
        } while (deleted == batchSize);
        return total;
    }

    public record Deleted(int sessions, int refreshTokens) {
    }
}