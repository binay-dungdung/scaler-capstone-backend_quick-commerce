package com.binaydungdung.quickcommerce.identity.repository;

import com.binaydungdung.quickcommerce.identity.domain.Account;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface AccountRepository extends JpaRepository<Account, UUID> {

    Optional<Account> findByEmail(String email);

    boolean existsByEmail(String email);

    /**
     +     * Locks the account row until the transaction ends, so two logins of the same account run one after the other
     +     * and both see each other's session. NO KEY UPDATE still lets other transactions insert rows that point at the
     +     * account, such as a refresh token from another device.
     +     */
    @Query(nativeQuery = true, value = "SELECT id FROM identity.accounts WHERE id = :id FOR NO KEY UPDATE")
    Optional<UUID> lockById(@Param("id") UUID id);
}