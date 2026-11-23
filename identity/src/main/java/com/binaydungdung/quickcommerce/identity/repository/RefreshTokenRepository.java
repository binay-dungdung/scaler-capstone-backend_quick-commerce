package com.binaydungdung.quickcommerce.identity.repository;

import com.binaydungdung.quickcommerce.identity.domain.RefreshTokenRecord;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

public interface RefreshTokenRepository extends JpaRepository<RefreshTokenRecord, UUID> {

    Optional<RefreshTokenRecord> findByTokenHash(String tokenHash);

    /** Marks the token as used only if it is still active. Returns 0 when another request already used it. */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update RefreshTokenRecord t set t.revoked = true, t.replacedByTokenId = :replacedBy
            where t.id = :id and t.revoked = false""")
    int markReplaced(@Param("id") UUID id, @Param("replacedBy") UUID replacedBy);

    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update RefreshTokenRecord t set t.revoked = true where t.sessionId = :sessionId and t.revoked = false")
    int revokeAllForSession(@Param("sessionId") UUID sessionId);

    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update RefreshTokenRecord t set t.revoked = true where t.accountId = :accountId and t.revoked = false")
    int revokeAllForAccount(@Param("accountId") UUID accountId);
}