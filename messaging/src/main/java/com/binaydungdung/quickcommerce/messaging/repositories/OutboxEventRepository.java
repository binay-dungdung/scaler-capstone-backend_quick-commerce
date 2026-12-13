package com.binaydungdung.quickcommerce.messaging.repositories;

import com.binaydungdung.quickcommerce.messaging.models.OutboxEvent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** Only the relay instance holding the lease reads and updates waiting events, so no query here locks rows. */
public interface OutboxEventRepository extends JpaRepository<OutboxEvent, UUID> {

    /** Up to {@code limit} events not sent and not given up on, in the order they were written. */
    @Query(nativeQuery = true, value = """
            SELECT * FROM messaging.outbox_events
            WHERE published_at IS NULL AND failed_at IS NULL
            ORDER BY position
            LIMIT :limit""")
    List<OutboxEvent> findWaiting(@Param("limit") int limit);

    @Transactional
    @Modifying
    @Query("""
            update OutboxEvent e set e.publishedAt = :now, e.attempts = e.attempts + 1
            where e.id in :ids and e.publishedAt is null""")
    int markPublished(@Param("ids") Collection<UUID> ids, @Param("now") Instant now);

    /** Counts a send Kafka did not take; the event stays waiting and is sent again on a later run. */
    @Transactional
    @Modifying
    @Query("""
            update OutboxEvent e set e.attempts = e.attempts + 1, e.lastError = :error
            where e.id = :id and e.publishedAt is null""")
    int recordFailedAttempt(@Param("id") UUID id, @Param("error") String error);

    /** Gives up on an event Kafka will never take, so the events after it are not held up. */
    @Transactional
    @Modifying
    @Query("""
            update OutboxEvent e set e.attempts = e.attempts + 1, e.lastError = :error, e.failedAt = :now
            where e.id = :id and e.publishedAt is null""")
    int markFailed(@Param("id") UUID id, @Param("now") Instant now, @Param("error") String error);

    /** How many events are waiting, and when the oldest of them was written. Reads only the partial index's rows. */
    @Query("""
            select count(e) as total, min(e.createdAt) as oldestCreatedAt
            from OutboxEvent e where e.publishedAt is null and e.failedAt is null""")
    WaitingEvents findWaitingSummary();

    /** Deletes up to {@code limit} events that were sent before the cutoff. */
    @Transactional
    @Modifying
    @Query(nativeQuery = true, value = """
            DELETE FROM messaging.outbox_events WHERE id IN (
                SELECT id FROM messaging.outbox_events
                WHERE published_at < :cutoff
                LIMIT :limit FOR UPDATE SKIP LOCKED)""")
    int deletePublishedBefore(@Param("cutoff") Instant cutoff, @Param("limit") int limit);

    /** The oldest is null when nothing is waiting. */
    interface WaitingEvents {

        long getTotal();

        Instant getOldestCreatedAt();
    }
}
