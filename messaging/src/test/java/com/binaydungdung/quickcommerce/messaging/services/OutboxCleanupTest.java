package com.binaydungdung.quickcommerce.messaging.services;

import com.binaydungdung.quickcommerce.messaging.MessagingTestSupport;
import com.binaydungdung.quickcommerce.messaging.repositories.OutboxEventRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Runs against real Postgres, because the cleanup is native DELETE statements. */
@SpringBootTest
class OutboxCleanupTest {

    private static final Instant NOW = Instant.parse("2026-12-12T10:00:00Z");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        MessagingTestSupport.register(registry);
    }

    @Autowired
    private OutboxEventRepository outbox;
    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void setUp() {
        jdbc.update("DELETE FROM messaging.outbox_events");
        jdbc.update("DELETE FROM messaging.processed_events");
    }

    @Test
    void deleteSentShouldDeleteOnlyEventsSentBeforeKeepFor() {
        UUID old = event(NOW.minus(Duration.ofDays(4)), null);
        UUID recent = event(NOW.minus(Duration.ofDays(2)), null);
        UUID waiting = event(null, null);
        UUID givenUp = event(null, NOW.minus(Duration.ofDays(30)));

        assertThat(cleanup(100).deleteSent()).isOne();

        assertThat(jdbc.queryForList("SELECT id FROM messaging.outbox_events", UUID.class))
                .containsExactlyInAnyOrder(recent, waiting, givenUp).doesNotContain(old);
    }

    @Test
    void deleteSentShouldKeepDeletingBatchesUntilNothingLeft() {
        for (int i = 0; i < 5; i++) {
            event(NOW.minus(Duration.ofDays(10)), null);
        }

        assertThat(cleanup(2).deleteSent()).isEqualTo(5);
        assertThat(outbox.count()).isZero();
    }

    @Test
    void deleteProcessedShouldForgetOnlyEventsHandledBeforeKeepFor() {
        processed("order-emails", NOW.minus(Duration.ofDays(15)));
        processed("order-emails", NOW.minus(Duration.ofDays(15)));
        processed("audit-log", NOW.minus(Duration.ofDays(13)));

        assertThat(cleanup(1).deleteProcessed()).isEqualTo(2);
        assertThat(jdbc.queryForList("SELECT consumer FROM messaging.processed_events", String.class))
                .containsExactly("audit-log");
    }

    private OutboxCleanup cleanup(int batchSize) {
        return new OutboxCleanup(outbox, jdbc, Duration.ofDays(3), Duration.ofDays(14), batchSize,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private UUID event(Instant publishedAt, Instant failedAt) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO messaging.outbox_events (id, topic, message_key, event_type, payload, correlation_id,
                                                     occurred_at, created_at, published_at, failed_at)
                VALUES (?, 'ordering.order-events', 'order-1', 'OrderStatusChanged', '{}'::jsonb, ?, ?, ?, ?, ?)""",
                id, UUID.randomUUID(), Timestamp.from(NOW.minus(Duration.ofDays(40))),
                Timestamp.from(NOW.minus(Duration.ofDays(40))), timestamp(publishedAt), timestamp(failedAt));
        return id;
    }

    private void processed(String consumer, Instant at) {
        jdbc.update("INSERT INTO messaging.processed_events (consumer, event_id, processed_at) VALUES (?, ?, ?)",
                consumer, UUID.randomUUID(), Timestamp.from(at));
    }

    private static Timestamp timestamp(Instant instant) {
        return instant == null ? null : Timestamp.from(instant);
    }
}
