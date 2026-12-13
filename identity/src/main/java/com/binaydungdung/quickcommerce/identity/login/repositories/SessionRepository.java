package com.binaydungdung.quickcommerce.identity.login.repositories;

import com.binaydungdung.quickcommerce.identity.login.models.Session;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface SessionRepository extends JpaRepository<Session, UUID> {

    boolean existsByIdAndRevokedAtIsNull(UUID id);

    default boolean isActive(UUID id) {
        return existsByIdAndRevokedAtIsNull(id);
    }

    /** The account's active sessions, the most recently used first. */
    @Query("""
        select s.id from Session s where s.accountId = :accountId and s.revokedAt is null
        order by s.lastUsedAt desc, s.createdAt desc, s.id""")
    List<UUID> findActiveIdsMostRecentFirst(@Param("accountId") UUID accountId);

    /** Finds the sessions that one revokeAllForAccount call ended, by the exact time it wrote. */
    @Query("select s.id from Session s where s.accountId = :accountId and s.revokedAt = :revokedAt")
    List<UUID> findIdsRevokedAt(@Param("accountId") UUID accountId, @Param("revokedAt") Instant revokedAt);

    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update Session s set s.lastUsedAt = :lastUsedAt
            where s.id = :id and s.revokedAt is null and s.lastUsedAt < :lastUsedAt""")
    int updateLastUsedAt(@Param("id") UUID id, @Param("lastUsedAt") Instant lastUsedAt);

    /** Revokes the session only if it belongs to the account and is still active. Returns the rows changed. */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update Session s set s.revokedAt = :revokedAt
            where s.id = :id and s.accountId = :accountId and s.revokedAt is null""")
    int revoke(@Param("id") UUID id, @Param("accountId") UUID accountId, @Param("revokedAt") Instant revokedAt);

    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update Session s set s.revokedAt = :revokedAt
            where s.accountId = :accountId and s.revokedAt is null""")
    int revokeAllForAccount(@Param("accountId") UUID accountId, @Param("revokedAt") Instant revokedAt);

    /** Deletes up to {@code limit} sessions that were logged out or revoked before the cutoff. */
    @Transactional
    @Modifying
    @Query(nativeQuery = true, value = """
            DELETE FROM identity.sessions WHERE id IN (
            SELECT id FROM identity.sessions
            WHERE revoked_at < :cutoff
            LIMIT :limit FOR UPDATE SKIP LOCKED)""")
    int deleteEndedBefore(@Param("cutoff") Instant cutoff, @Param("limit") int limit);

    /**
     * Deletes up to {@code limit} sessions that were never ended but whose every refresh token expired before the
     * cutoff. A session's newest token expires after its last use, so last_used_at narrows the search.
     */
    @Transactional
    @Modifying
    @Query(nativeQuery = true, value = """
        DELETE FROM identity.sessions WHERE id IN (
            SELECT s.id FROM identity.sessions s
            WHERE s.revoked_at IS NULL AND s.last_used_at < :cutoff
            AND NOT EXISTS (SELECT 1 FROM identity.refresh_tokens t
                                WHERE t.session_id = s.id AND t.expires_at >= :cutoff)
            LIMIT :limit FOR UPDATE OF s SKIP LOCKED)""")
    int deleteExpiredBefore(@Param("cutoff") Instant cutoff, @Param("limit") int limit);

    /** Deletes every session of the account, and with them their refresh tokens, which cascade. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(nativeQuery = true, value = "DELETE FROM identity.sessions WHERE account_id = :accountId")
    int deleteByAccountId(@Param("accountId") UUID accountId);
}