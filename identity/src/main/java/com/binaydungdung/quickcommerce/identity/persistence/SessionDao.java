package com.binaydungdung.quickcommerce.identity.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.UUID;

interface SessionDao extends JpaRepository<SessionEntity, UUID> {

    boolean existsByIdAndRevokedAtIsNull(UUID id);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update SessionEntity s set s.lastUsedAt = :lastUsedAt
            where s.id = :id and s.revokedAt is null and s.lastUsedAt < :lastUsedAt""")
    int updateLastUsedAt(@Param("id") UUID id, @Param("lastUsedAt") Instant lastUsedAt);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update SessionEntity s set s.revokedAt = :revokedAt
            where s.id = :id and s.accountId = :accountId and s.revokedAt is null""")
    int revoke(@Param("id") UUID id, @Param("accountId") UUID accountId, @Param("revokedAt") Instant revokedAt);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update SessionEntity s set s.revokedAt = :revokedAt
            where s.accountId = :accountId and s.revokedAt is null""")
    int revokeAllForAccount(@Param("accountId") UUID accountId, @Param("revokedAt") Instant revokedAt);
}