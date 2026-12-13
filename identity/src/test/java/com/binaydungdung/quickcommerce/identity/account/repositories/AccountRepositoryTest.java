package com.binaydungdung.quickcommerce.identity.account.repositories;

import com.binaydungdung.quickcommerce.identity.PostgresTestBase;
import com.binaydungdung.quickcommerce.identity.account.models.Account;
import com.binaydungdung.quickcommerce.identity.account.models.AccountStatus;
import com.binaydungdung.quickcommerce.identity.api.account.Role;
import com.binaydungdung.quickcommerce.identity.password.models.PasswordHash;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AccountRepositoryTest extends PostgresTestBase {

    private static final Instant NOW = Instant.parse("2026-11-22T10:00:00.123456Z");

    @Autowired
    private AccountRepository repository;
    @Autowired
    private EntityManager entityManager;

    @Test
    void findByIdShouldReturnAccountExactlyAsSaved() {
        Account account = newAccount("binay@example.com");

        repository.save(account);
        flushAndClear();

        Account found = repository.findById(account.getId()).orElseThrow();
        assertThat(found.getEmail()).isEqualTo("binay@example.com");
        assertThat(found.getDisplayName()).isEqualTo("Binay");
        assertThat(found.getPasswordHash()).isEqualTo(account.getPasswordHash());
        assertThat(found.getRoles()).containsExactly(Role.CUSTOMER);
        assertThat(found.getStatus()).isEqualTo(AccountStatus.ACTIVE);
        assertThat(found.getCreatedAt()).isEqualTo(NOW.truncatedTo(ChronoUnit.MICROS));
    }

    @Test
    void findByEmailShouldReturnAccount() {
        Account account = newAccount("binay@example.com");
        repository.save(account);
        flushAndClear();

        assertThat(repository.findByEmail("binay@example.com")).map(Account::getId).contains(account.getId());
        assertThat(repository.existsByEmail("binay@example.com")).isTrue();
        assertThat(repository.findByEmail("nobody@example.com")).isEmpty();
        assertThat(repository.existsByEmail("nobody@example.com")).isFalse();
    }

    @Test
    void saveWhenAccountWasLoadedShouldUpdateSameRow() {
        Account account = newAccount("binay@example.com");
        repository.save(account);
        flushAndClear();

        Account loaded = repository.findById(account.getId()).orElseThrow();
        loaded.lock();
        loaded.changePassword(new PasswordHash("$2a$12$stronger"));
        repository.save(loaded);
        flushAndClear();

        Account updated = repository.findById(account.getId()).orElseThrow();
        assertThat(updated.getStatus()).isEqualTo(AccountStatus.LOCKED);
        assertThat(updated.getPasswordHash()).isEqualTo(new PasswordHash("$2a$12$stronger"));
        assertThat(count("select count(*) from identity.accounts")).isEqualTo(1);
    }

    @Test
    void saveWhenEmailIsTakenShouldBeRejectedByDatabase() {
        repository.save(newAccount("binay@example.com"));
        flushAndClear();

        repository.save(newAccount("binay@example.com"));

        assertThatThrownBy(this::flushAndClear).rootCause().hasMessageContaining("uq_accounts_email");
    }

    @Test
    void flywayShouldKeepMigrationHistoryInIdentitySchema() {
        assertThat(count("select count(*) from identity.flyway_schema_history where version is not null and success"))
                .isEqualTo(10);
    }

    private Account newAccount(String email) {
        return Account.register(email, new PasswordHash("$2a$12$hash"), "Binay", NOW);
    }

    private void flushAndClear() {
        entityManager.flush();
        entityManager.clear();
    }

    private long count(String sql) {
        return ((Number) entityManager.createNativeQuery(sql).getSingleResult()).longValue();
    }
}