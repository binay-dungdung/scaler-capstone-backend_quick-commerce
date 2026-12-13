package com.binaydungdung.quickcommerce.notification.email.repositories;

import com.binaydungdung.quickcommerce.notification.email.models.OutboxEmail;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * The sender writes the result of an attempt only while the row still shows that attempt. If its lease ran out and
 * another sender claimed the email again, the attempt count has moved on and the late write changes nothing.
 */
public interface OutboxEmailRepository extends JpaRepository<OutboxEmail, UUID> {

    /**
     * Locks up to {@code limit} due emails, oldest first, and skips rows another sender has locked. Must run in the
     * transaction that claims them.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    @Query(nativeQuery = true, value = """
            SELECT * FROM notification.email_outbox
            WHERE failed_at IS NULL AND next_attempt_at <= :now
            ORDER BY next_attempt_at
            LIMIT :limit FOR UPDATE SKIP LOCKED""")
    List<OutboxEmail> lockDue(@Param("now") Instant now, @Param("limit") int limit);

    @Transactional
    @Modifying
    @Query("delete from OutboxEmail e where e.id = :id and e.attempts = :attempts")
    int deleteSent(@Param("id") UUID id, @Param("attempts") int attempts);

    @Transactional
    @Modifying
    @Query("""
            update OutboxEmail e set e.nextAttemptAt = :nextAttemptAt, e.lastError = :error
            where e.id = :id and e.attempts = :attempts""")
    int scheduleRetry(@Param("id") UUID id, @Param("attempts") int attempts,
                      @Param("nextAttemptAt") Instant nextAttemptAt, @Param("error") String error);

    /**
     * Puts back a claimed email that was never tried, because the email provider could not be reached: takes back the
     * attempt the claim counted and makes it due at {@code dueAt}. A sender whose earlier lease ended may then find
     * its own attempt count again and write its result, which is still true, because that sender did try the email.
     */
    @Transactional
    @Modifying
    @Query("""
            update OutboxEmail e set e.attempts = e.attempts - 1, e.nextAttemptAt = :dueAt
            where e.id = :id and e.attempts = :attempts""")
    int putBack(@Param("id") UUID id, @Param("attempts") int attempts, @Param("dueAt") Instant dueAt);

    /** Erases the body, because it can hold a one-time link, and keeps the rest so the failure can be looked into. */
    @Transactional
    @Modifying
    @Query("""
            update OutboxEmail e set e.failedAt = :now, e.lastError = :error, e.body = null
            where e.id = :id and e.attempts = :attempts""")
    int markFailed(@Param("id") UUID id, @Param("attempts") int attempts, @Param("now") Instant now,
                   @Param("error") String error);

    /**
     * How many emails are not sent yet and not given up on, and when the oldest of them was queued. The partial index
     * on next_attempt_at already holds only these rows, so the query does not read the emails that were given up on.
     */
    @Query("""
            select count(e) as total, min(e.createdAt) as oldestCreatedAt
            from OutboxEmail e where e.failedAt is null""")
    WaitingEmails findWaiting();

    /** Deletes up to {@code limit} emails the outbox gave up on before the cutoff. */
    @Transactional
    @Modifying
    @Query(nativeQuery = true, value = """
            DELETE FROM notification.email_outbox WHERE id IN (
                SELECT id FROM notification.email_outbox
                WHERE failed_at < :cutoff
                LIMIT :limit FOR UPDATE SKIP LOCKED)""")
    int deleteFailedBefore(@Param("cutoff") Instant cutoff, @Param("limit") int limit);

    /** The oldest is null when nothing is waiting. */
    interface WaitingEmails {

        long getTotal();

        Instant getOldestCreatedAt();
    }
}