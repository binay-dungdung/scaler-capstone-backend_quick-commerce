package com.binaydungdung.quickcommerce.identity.otp.repositories;

import com.binaydungdung.quickcommerce.identity.otp.models.OtpCode;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Only ADD_MOBILE_NUMBER codes have an account, so the queries tell the two purposes apart by account_id (see the
 * ck_otp_codes_account check).
 */
public interface OtpCodeRepository extends JpaRepository<OtpCode, UUID> {

    /**
     * The number's login code that has not ended, locked until the transaction ends. Two tries with the same code run
     * one after the other, so a code is used once and every wrong try is counted.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select c from OtpCode c
            where c.mobileNumber = :number and c.accountId is null and c.endedAt is null""")
    Optional<OtpCode> lockLiveLoginCode(@Param("number") String number);

    /** Like lockLiveLoginCode, for the account's code that adds a number. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select c from OtpCode c
            where c.accountId = :accountId and c.endedAt is null""")
    Optional<OtpCode> lockLiveAddNumberCode(@Param("accountId") UUID accountId);

    /** When the number was last sent a login code, ended codes included. */
    @Query("""
            select max(c.createdAt) from OtpCode c
            where c.mobileNumber = :number and c.accountId is null""")
    Optional<Instant> findLastLoginCodeCreatedAt(@Param("number") String number);

    /** When the account last asked for a code to add the number, ended codes included. */
    @Query("""
            select max(c.createdAt) from OtpCode c
            where c.accountId = :accountId and c.mobileNumber = :number""")
    Optional<Instant> findLastAddNumberCodeCreatedAt(@Param("accountId") UUID accountId,
                                                     @Param("number") String number);

    @Query("""
            select count(c) from OtpCode c
            where c.mobileNumber = :number and c.accountId is null and c.createdAt > :since""")
    long countLoginCodesSince(@Param("number") String number, @Param("since") Instant since);

    @Query("""
            select count(c) from OtpCode c
            where c.accountId = :accountId and c.createdAt > :since""")
    long countAddNumberCodesSince(@Param("accountId") UUID accountId, @Param("since") Instant since);

    /**
     * Ends the number's login code that has not ended, if there is one, with the reason. The entity is changed before
     * this runs, so flushing first and clearing after keeps loaded codes from going stale.
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(nativeQuery = true, value = """
            UPDATE identity.otp_codes SET ended_at = :now, end_reason = :reason
            WHERE mobile_number = :number AND account_id IS NULL AND ended_at IS NULL""")
    int endLiveLoginCode(@Param("number") String number, @Param("reason") String reason, @Param("now") Instant now);

    /** Like endLiveLoginCode, for the account's code that adds a number. */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(nativeQuery = true, value = """
            UPDATE identity.otp_codes SET ended_at = :now, end_reason = :reason
            WHERE account_id = :accountId AND ended_at IS NULL""")
    int endLiveAddNumberCode(@Param("accountId") UUID accountId, @Param("reason") String reason,
                             @Param("now") Instant now);

    /** Deletes up to {@code limit} codes that expired before the cutoff, ended or not. */
    @Transactional
    @Modifying
    @Query(nativeQuery = true, value = """
            DELETE FROM identity.otp_codes WHERE id IN (
                SELECT id FROM identity.otp_codes
                WHERE expires_at < :cutoff
                LIMIT :limit FOR UPDATE SKIP LOCKED)""")
    int deleteExpiredBefore(@Param("cutoff") Instant cutoff, @Param("limit") int limit);

    /** Deletes the account's codes for adding a number. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(nativeQuery = true, value = "DELETE FROM identity.otp_codes WHERE account_id = :accountId")
    int deleteByAccountId(@Param("accountId") UUID accountId);

    /** Deletes the number's login codes, which name the number but no account. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(nativeQuery = true, value = """
            DELETE FROM identity.otp_codes WHERE account_id IS NULL AND mobile_number = :number""")
    int deleteLoginCodes(@Param("number") String number);
}
