package com.binaydungdung.quickcommerce.messaging.services;

import com.binaydungdung.quickcommerce.messaging.api.ProcessedEvents;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.util.UUID;

/**
 * One INSERT ... ON CONFLICT DO NOTHING. If two instances get the same event at once, the second insert waits for the
 * first transaction: when it commits, the second finds the row and skips; when it rolls back, the second goes ahead.
 */
public class DefaultProcessedEvents implements ProcessedEvents {

    private final JdbcTemplate jdbc;
    private final Clock clock;

    public DefaultProcessedEvents(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean markProcessed(String consumer, UUID eventId) {
        return jdbc.update("""
                INSERT INTO messaging.processed_events (consumer, event_id, processed_at) VALUES (?, ?, ?)
                ON CONFLICT (consumer, event_id) DO NOTHING""",
                consumer, eventId, Timestamp.from(clock.instant())) == 1;
    }
}
