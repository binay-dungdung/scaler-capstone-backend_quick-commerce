package com.binaydungdung.quickcommerce.identity.persistence;

import com.binaydungdung.quickcommerce.identity.api.AccountId;
import com.binaydungdung.quickcommerce.identity.api.Role;
import com.binaydungdung.quickcommerce.identity.domain.Account;
import com.binaydungdung.quickcommerce.identity.domain.AccountStatus;
import com.binaydungdung.quickcommerce.identity.domain.PasswordHash;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.EnumSet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Import(JpaAccountRepository.class)
class JpaAccountRepositoryTest extends PostgresTestBase {

    private static final Instant NOW = Instant.parse("2026-11-22T10:00:00.123456Z");

    @Autowired
    private JpaAccountRepository repository;
    @Autowired
    private EntityManager entityManager;

    @Test
    void savedAccountComesBackExactlyAsItWasStored() {
        Account account = newAccount("binay@example.com");

        repository.save(account);
        flushAndClear();

        Account found = repository.findById(account.id()).orElseThrow();
        assertThat(found.email()).isEqualTo("binay@example.com");
        assertThat(found.displayName()).isEqualTo("Binay");
        assertThat(found.passwordHash()).isEqualTo(account.passwordHash());
        assertThat(found.roles()).containsExactly(Role.CUSTOMER);
        assertThat(found.status()).isEqualTo(AccountStatus.ACTIVE);
        assertThat(found.createdAt()).isEqualTo(NOW.truncatedTo(ChronoUnit.MICROS));
    }

    @Test
    void accountIsFoundByEmail() {
        Account account = newAccount("binay@example.com");
        repository.save(account);
        flushAndClear();

        assertThat(repository.findByEmail("binay@example.com")).map(Account::id).contains(account.id());
        assertThat(repository.existsByEmail("binay@example.com")).isTrue();
        assertThat(repository.findByEmail("nobody@example.com")).isEmpty();
        assertThat(repository.existsByEmail("nobody@example.com")).isFalse();
    }

    @Test
    void savingAgainUpdatesTheSameRow() {
        Account account = newAccount("binay@example.com");
        repository.save(account);
        flushAndClear();

        Account loaded = repository.findById(account.id()).orElseThrow();
        loaded.lock();
        loaded.changePassword(new PasswordHash("$2a$12$stronger"));
        repository.save(loaded);
        flushAndClear();

        Account updated = repository.findById(account.id()).orElseThrow();
        assertThat(updated.status()).isEqualTo(AccountStatus.LOCKED);
        assertThat(updated.passwordHash()).isEqualTo(new PasswordHash("$2a$12$stronger"));
        assertThat(count("select count(*) from identity.accounts")).isEqualTo(1);
    }

    @Test
    void rolesAreReplacedNotAppended() {
        Account account = newAccount("binay@example.com");
        repository.save(account);
        flushAndClear();

        Account withNewRoles = Account.restore(account.id(), account.email(), account.passwordHash(),
                account.displayName(), EnumSet.of(Role.RIDER, Role.STORE_OPERATOR), account.status(), account.createdAt());
        repository.save(withNewRoles);
        flushAndClear();

        assertThat(repository.findById(account.id()).orElseThrow().roles())
                .containsExactlyInAnyOrder(Role.RIDER, Role.STORE_OPERATOR);
    }

    @Test
    void secondAccountWithTheSameEmailIsRejectedByTheDatabase() {
        repository.save(newAccount("binay@example.com"));
        flushAndClear();

        repository.save(newAccount("binay@example.com"));

        assertThatThrownBy(this::flushAndClear).rootCause().hasMessageContaining("uq_accounts_email");
    }

    @Test
    void migrationHistoryLivesInTheIdentitySchema() {
        assertThat(count("select count(*) from identity.flyway_schema_history where version = '1' and success"))
                .isEqualTo(1);
    }

    private Account newAccount(String email) {
        return Account.register(AccountId.newId(), email, new PasswordHash("$2a$12$hash"), "Binay", NOW);
    }

    private void flushAndClear() {
        entityManager.flush();
        entityManager.clear();
    }

    private long count(String sql) {
        return ((Number) entityManager.createNativeQuery(sql).getSingleResult()).longValue();
    }
}