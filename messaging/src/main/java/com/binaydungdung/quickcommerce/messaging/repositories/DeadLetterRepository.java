package com.binaydungdung.quickcommerce.messaging.repositories;

import com.binaydungdung.quickcommerce.messaging.models.DeadLetter;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

public interface DeadLetterRepository extends JpaRepository<DeadLetter, UUID> {

    /**
     * Keeps the message unless the same consumer already kept it from the same place. The dead-letter topic can hand
     * the handler a message twice, after a restart, so the second insert does nothing. Returns 1 when it was kept.
     */
    @Transactional
    @Modifying
    @Query(nativeQuery = true, value = """
            INSERT INTO messaging.dead_letters (id, consumer, topic, topic_partition, topic_offset, message_key,
                                                event_id, event_type, payload, error, failed_at)
            VALUES (:id, :consumer, :topic, :partition, :offset, :key, :eventId, :eventType, :payload, :error, :now)
            ON CONFLICT (consumer, topic, topic_partition, topic_offset) DO NOTHING""")
    int insertIfAbsent(@Param("id") UUID id, @Param("consumer") String consumer, @Param("topic") String topic,
                       @Param("partition") int partition, @Param("offset") long offset, @Param("key") String key,
                       @Param("eventId") UUID eventId, @Param("eventType") String eventType,
                       @Param("payload") String payload, @Param("error") String error, @Param("now") Instant now);

    Slice<DeadLetter> findByReplayedAtIsNullOrderByFailedAtDescIdAsc(Pageable page);

    /**
     * Claims the message for sending again: sets who and when, only if nobody has yet. Returns 1 for the one caller
     * that may send it, so two admins pressing at once send it once, and no row stays locked while Kafka is called.
     */
    @Transactional
    @Modifying
    @Query("""
            update DeadLetter d set d.replayedAt = :now, d.replayedBy = :by
            where d.id = :id and d.replayedAt is null""")
    int markReplayed(@Param("id") UUID id, @Param("by") UUID by, @Param("now") Instant now);

    /** Takes the claim back after Kafka did not take the message, so it can be sent again later. */
    @Transactional
    @Modifying
    @Query("""
            update DeadLetter d set d.replayedAt = null, d.replayedBy = null
            where d.id = :id and d.replayedAt = :claimedAt""")
    int undoReplay(@Param("id") UUID id, @Param("claimedAt") Instant claimedAt);
}
