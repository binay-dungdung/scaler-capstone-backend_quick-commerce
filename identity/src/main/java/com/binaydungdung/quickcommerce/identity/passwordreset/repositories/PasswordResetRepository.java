package com.binaydungdung.quickcommerce.identity.passwordreset.repositories;

import com.binaydungdung.quickcommerce.identity.passwordreset.models.PasswordReset;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface PasswordResetRepository extends JpaRepository<PasswordReset, UUID> {

    Optional<PasswordReset> findByTokenHash(String tokenHash);

    /**
     * Stores the reset, or replaces the unused one of the same account, in one statement. So an account has at most
     * one unused reset even when two requests for it arrive together, and only the newest link works. A replaced row
     * keeps its id.
     */
    default void saveReplacingUnused(PasswordReset reset) {
        insertOrReplaceUnused(reset.getId(), reset.getAccountId(), reset.getTokenHash(), reset.getCreatedAt(),
                reset.getExpiresAt());
    }

    @Transactional
    @Modifying
    @Query(nativeQuery = true, value = """
            INSERT INTO identity.password_resets (id, account_id, token_hash, created_at, expires_at)
            VALUES (:id, :accountId, :tokenHash, :createdAt, :expiresAt)
            ON CONFLICT (account_id) WHERE used_at IS NULL DO UPDATE SET
                token_hash = EXCLUDED.token_hash,
                created_at = EXCLUDED.created_at,
                expires_at = EXCLUDED.expires_at""")
    void insertOrReplaceUnused(@Param("id") UUID id, @Param("accountId") UUID accountId,
                               @Param("tokenHash") String tokenHash, @Param("createdAt") Instant createdAt,
                               @Param("expiresAt") Instant expiresAt);

    /**
     * Marks the reset as used only if it is unused and has not expired. Returns 0 when it cannot be used, including
     * when another request used it first: that request holds the row lock, and this update waits for it and then finds
     * it used.
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update PasswordReset r set r.usedAt = :now
            where r.id = :id and r.usedAt is null and r.expiresAt > :now""")
    int markUsed(@Param("id") UUID id, @Param("now") Instant now);

    /** Deletes up to {@code limit} resets that expired before the cutoff, used or not. */
    @Transactional
    @Modifying
    @Query(nativeQuery = true, value = """
            DELETE FROM identity.password_resets WHERE id IN (
                SELECT id FROM identity.password_resets
                WHERE expires_at < :cutoff
                LIMIT :limit FOR UPDATE SKIP LOCKED)""")
    int deleteExpiredBefore(@Param("cutoff") Instant cutoff, @Param("limit") int limit);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(nativeQuery = true, value = "DELETE FROM identity.password_resets WHERE account_id = :accountId")
    int deleteByAccountId(@Param("accountId") UUID accountId);
}