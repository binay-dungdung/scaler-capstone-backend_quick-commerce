package com.binaydungdung.quickcommerce.identity.registration.repositories;

import com.binaydungdung.quickcommerce.identity.registration.models.PendingRegistration;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface PendingRegistrationRepository extends JpaRepository<PendingRegistration, UUID> {

    Optional<PendingRegistration> findByTokenHash(String tokenHash);

    /**
     * Stores the registration, or replaces the unconfirmed one for the same email, in one statement. So an email has
     * at most one unconfirmed registration even when two requests for it arrive together, and only the newest link
     * works. A replaced row keeps its id.
     */
    default void saveReplacingUnconfirmed(PendingRegistration registration) {
        insertOrReplaceUnconfirmed(registration.getId(), registration.getEmail(),
                registration.getPasswordHash().encodedValue(), registration.getDisplayName(),
                registration.getTokenHash(), registration.getCreatedAt(), registration.getExpiresAt());
    }

    @Transactional
    @Modifying
    @Query(nativeQuery = true, value = """
            INSERT INTO identity.pending_registrations
                (id, email, password_hash, display_name, token_hash, created_at, expires_at)
            VALUES (:id, :email, :passwordHash, :displayName, :tokenHash, :createdAt, :expiresAt)
            ON CONFLICT (email) WHERE confirmed_at IS NULL DO UPDATE SET
                password_hash = EXCLUDED.password_hash,
                display_name = EXCLUDED.display_name,
                token_hash = EXCLUDED.token_hash,
                created_at = EXCLUDED.created_at,
                expires_at = EXCLUDED.expires_at""")
    void insertOrReplaceUnconfirmed(@Param("id") UUID id, @Param("email") String email,
                                    @Param("passwordHash") String passwordHash,
                                    @Param("displayName") String displayName, @Param("tokenHash") String tokenHash,
                                    @Param("createdAt") Instant createdAt, @Param("expiresAt") Instant expiresAt);

    /**
     * Marks the registration as confirmed only if it is unconfirmed and has not expired. Returns 0 when it cannot be
     * confirmed, including when another request confirmed it first: that request holds the row lock, and this update
     * waits for it and then finds it confirmed.
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update PendingRegistration r set r.confirmedAt = :now
            where r.id = :id and r.confirmedAt is null and r.expiresAt > :now""")
    int markConfirmed(@Param("id") UUID id, @Param("now") Instant now);

    /** Deletes up to {@code limit} registrations that expired before the cutoff, confirmed or not. */
    @Transactional
    @Modifying
    @Query(nativeQuery = true, value = """
            DELETE FROM identity.pending_registrations WHERE id IN (
                SELECT id FROM identity.pending_registrations
                WHERE expires_at < :cutoff
                LIMIT :limit FOR UPDATE SKIP LOCKED)""")
    int deleteExpiredBefore(@Param("cutoff") Instant cutoff, @Param("limit") int limit);
}