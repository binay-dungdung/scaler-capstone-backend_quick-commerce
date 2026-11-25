package com.binaydungdung.quickcommerce.identity.repository;

import com.binaydungdung.quickcommerce.identity.domain.Session;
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
}