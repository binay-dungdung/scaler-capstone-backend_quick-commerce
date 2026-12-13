package com.binaydungdung.quickcommerce.messaging.services;

import com.binaydungdung.quickcommerce.messaging.repositories.OutboxEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * Deletes outbox events sent longer than keepFor ago, and the record of events a consumer handled longer than
 * processedKeepFor ago. Events given up on stay, for a person to look into. Works like the other cleanups: every
 * instance runs it, each batch is its own transaction and skips rows another instance has locked.
 */
public class OutboxCleanup {

    private static final Logger log = LoggerFactory.getLogger(OutboxCleanup.class);

    private final OutboxEventRepository outbox;
    private final JdbcTemplate jdbc;
    private final Duration keepFor;
    private final Duration processedKeepFor;
    private final int batchSize;
    private final Clock clock;

    public OutboxCleanup(OutboxEventRepository outbox, JdbcTemplate jdbc, Duration keepFor, Duration processedKeepFor,
                         int batchSize, Clock clock) {
        this.outbox = outbox;
        this.jdbc = jdbc;
        this.keepFor = keepFor;
        this.processedKeepFor = processedKeepFor;
        this.batchSize = batchSize;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${messaging.outbox.cleanup.interval:PT1H}",
            initialDelayString = "${messaging.outbox.cleanup.interval:PT1H}")
    public void runOnSchedule() {
        int events = deleteSent();
        int processed = deleteProcessed();
        if (events > 0 || processed > 0) {
            log.info("event outbox cleanup deleted events={} processedEvents={}", events, processed);
        }
    }

    public int deleteSent() {
        Instant cutoff = clock.instant().minus(keepFor);
        int total = 0;
        int deleted;
        do {
            deleted = outbox.deletePublishedBefore(cutoff, batchSize);
            total += deleted;
        } while (deleted == batchSize);
        return total;
    }

    public int deleteProcessed() {
        Timestamp cutoff = Timestamp.from(clock.instant().minus(processedKeepFor));
        int total = 0;
        int deleted;
        do {
            deleted = jdbc.update("""
                    DELETE FROM messaging.processed_events WHERE (consumer, event_id) IN (
                        SELECT consumer, event_id FROM messaging.processed_events
                        WHERE processed_at < ?
                        LIMIT ? FOR UPDATE SKIP LOCKED)""", cutoff, batchSize);
            total += deleted;
        } while (deleted == batchSize);
        return total;
    }
}
