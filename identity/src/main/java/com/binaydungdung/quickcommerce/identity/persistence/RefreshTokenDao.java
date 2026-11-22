package com.binaydungdung.quickcommerce.identity.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

interface RefreshTokenDao extends JpaRepository<RefreshTokenEntity, UUID> {

    Optional<RefreshTokenEntity> findByTokenHash(String tokenHash);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update RefreshTokenEntity t set t.revoked = true, t.replacedByTokenId = :replacedBy
            where t.id = :id and t.revoked = false""")
    int markReplaced(@Param("id") UUID id, @Param("replacedBy") UUID replacedBy);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update RefreshTokenEntity t set t.revoked = true where t.sessionId = :sessionId and t.revoked = false")
    int revokeAllForSession(@Param("sessionId") UUID sessionId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update RefreshTokenEntity t set t.revoked = true where t.accountId = :accountId and t.revoked = false")
    int revokeAllForAccount(@Param("accountId") UUID accountId);
}