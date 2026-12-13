package com.binaydungdung.quickcommerce.identity.account.repositories;

import com.binaydungdung.quickcommerce.identity.account.models.Account;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface AccountRepository extends JpaRepository<Account, UUID> {

    Optional<Account> findByEmail(String email);

    boolean existsByEmail(String email);

    /**
     * The id of the account with the number, read without loading the account, so an account loaded after its row is
     * locked is read fresh from the database.
     */
    @Query(nativeQuery = true, value = "SELECT id FROM identity.accounts WHERE mobile_number = :number")
    Optional<UUID> findIdByMobileNumber(@Param("number") String number);

    /**
     * Holds a transaction-level advisory lock on the number until the transaction ends. Two accounts verifying the
     * same number at once then run one after the other, so the second sees the first's number and moves it instead of
     * failing on the unique constraint.
     */
    @Query(nativeQuery = true, value = """
            SELECT 1 FROM (
                SELECT pg_advisory_xact_lock(hashtextextended('identity.mobile-number:' || :number, 0))) l""")
    int lockMobileNumber(@Param("number") String number);

    /**
     +     * Locks the account row until the transaction ends, so two logins of the same account run one after the other
     +     * and both see each other's session. NO KEY UPDATE still lets other transactions insert rows that point at the
     +     * account, such as a refresh token from another device.
     +     */
    @Query(nativeQuery = true, value = "SELECT id FROM identity.accounts WHERE id = :id FOR NO KEY UPDATE")
    Optional<UUID> lockById(@Param("id") UUID id);

    /**
     * Locks the account row like {@link #lockById} and reads the password hash stored now, not the one loaded earlier
     * in the transaction. Login uses it to make sure the password it checked was not changed while it was checking.
     */
    @Query(nativeQuery = true, value = "SELECT password_hash FROM identity.accounts WHERE id = :id FOR NO KEY UPDATE")
    Optional<String> lockAndGetPasswordHash(@Param("id") UUID id);

    /**
     * Share locks the account row until the transaction ends. Taking a role locks the row with {@link #lockById}, which
     * waits for this lock, so a role checked under it cannot be taken away before the checking transaction ends.
     */
    @Query(nativeQuery = true, value = "SELECT id FROM identity.accounts WHERE id = :id FOR SHARE")
    Optional<UUID> lockForShare(@Param("id") UUID id);
}
