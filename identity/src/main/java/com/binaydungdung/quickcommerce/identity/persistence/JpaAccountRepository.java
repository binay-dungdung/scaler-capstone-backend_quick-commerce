package com.binaydungdung.quickcommerce.identity.persistence;

import com.binaydungdung.quickcommerce.identity.api.AccountId;
import com.binaydungdung.quickcommerce.identity.domain.Account;
import com.binaydungdung.quickcommerce.identity.domain.PasswordHash;
import com.binaydungdung.quickcommerce.identity.repository.AccountRepository;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

@Repository
class JpaAccountRepository implements AccountRepository {

    private final AccountDao jpa;

    JpaAccountRepository(AccountDao jpa) {
        this.jpa = jpa;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Account> findById(AccountId id) {
        return jpa.findById(id.value()).map(JpaAccountRepository::toDomain);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Account> findByEmail(String email) {
        return jpa.findByEmail(email).map(JpaAccountRepository::toDomain);
    }

    @Override
    @Transactional(readOnly = true)
    public boolean existsByEmail(String email) {
        return jpa.existsByEmail(email);
    }

    @Override
    @Transactional
    public Account save(Account account) {
        AccountEntity entity = jpa.findById(account.id().value())
                .orElseGet(() -> new AccountEntity(account.id().value(), account.createdAt()));
        entity.update(account.email(), account.passwordHash().encodedValue(), account.displayName(),
                account.status(), account.roles());
        jpa.save(entity);
        return account;
    }

    private static Account toDomain(AccountEntity entity) {
        return Account.restore(new AccountId(entity.id()), entity.email(), new PasswordHash(entity.passwordHash()),
                entity.displayName(), entity.roles(), entity.status(), entity.createdAt());
    }
}