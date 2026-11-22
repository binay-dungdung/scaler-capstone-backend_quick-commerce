package com.binaydungdung.quickcommerce.identity.persistence;

import com.binaydungdung.quickcommerce.identity.api.AccountId;
import com.binaydungdung.quickcommerce.identity.api.ClientInfo;
import com.binaydungdung.quickcommerce.identity.api.SessionId;
import com.binaydungdung.quickcommerce.identity.domain.Account;
import com.binaydungdung.quickcommerce.identity.domain.PasswordHash;
import com.binaydungdung.quickcommerce.identity.domain.Session;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Import({JpaSessionRepository.class, JpaAccountRepository.class})
class JpaSessionRepositoryTest extends PostgresTestBase {

    private static final Instant NOW = Instant.parse("2026-11-22T10:00:00Z");

    @Autowired
    private JpaSessionRepository repository;
    @Autowired
    private JpaAccountRepository accounts;
    @Autowired
    private SessionDao dao;
    @Autowired
    private EntityManager entityManager;

    private AccountId binay;

    @BeforeEach
    void saveAccount() {
        binay = saveAccount("binay@example.com");
    }

    @Test
    void savedSessionIsStoredWithItsClientDetails() {
        Session session = repository.save(Session.start(binay, new ClientInfo("Firefox/133", "203.0.113.7"), NOW));
        flushAndClear();

        SessionEntity row = dao.findById(session.id().value()).orElseThrow();
        assertThat(row.accountId()).isEqualTo(binay.value());
        assertThat(row.userAgent()).isEqualTo("Firefox/133");
        assertThat(row.ipAddress()).isEqualTo("203.0.113.7");
        assertThat(row.createdAt()).isEqualTo(NOW);
        assertThat(row.lastUsedAt()).isEqualTo(NOW);
        assertThat(row.revokedAt()).isNull();
        assertThat(repository.isActive(session.id())).isTrue();
        assertThat(repository.isActive(SessionId.newId())).isFalse();
    }

    @Test
    void revokeOnlyMatchesTheOwningAccountAndAnActiveSession() {
        AccountId other = saveAccount("other@example.com");
        Session session = repository.save(Session.start(binay, ClientInfo.unknown(), NOW));
        flushAndClear();

        assertThat(repository.revoke(session.id(), other, NOW.plusSeconds(60))).isFalse();
        assertThat(repository.isActive(session.id())).isTrue();

        assertThat(repository.revoke(session.id(), binay, NOW.plusSeconds(60))).isTrue();
        assertThat(repository.isActive(session.id())).isFalse();
        assertThat(repository.revoke(session.id(), binay, NOW.plusSeconds(120))).isFalse();
        assertThat(dao.findById(session.id().value()).orElseThrow().revokedAt()).isEqualTo(NOW.plusSeconds(60));
    }

    @Test
    void revokeAllForAccountCountsOnlyActiveSessionsOfThatAccount() {
        AccountId other = saveAccount("other@example.com");
        repository.save(Session.start(binay, ClientInfo.unknown(), NOW));
        repository.save(Session.start(binay, ClientInfo.unknown(), NOW));
        Session alreadyRevoked = repository.save(Session.start(binay, ClientInfo.unknown(), NOW));
        Session otherSession = repository.save(Session.start(other, ClientInfo.unknown(), NOW));
        repository.revoke(alreadyRevoked.id(), binay, NOW);

        assertThat(repository.revokeAllForAccount(binay, NOW.plusSeconds(60))).isEqualTo(2);
        assertThat(repository.isActive(otherSession.id())).isTrue();
    }

    @Test
    void lastUsedAtOnlyMovesForwardAndIgnoresRevokedSessions() {
        Session session = repository.save(Session.start(binay, ClientInfo.unknown(), NOW));
        Instant later = NOW.plus(Duration.ofMinutes(10));

        repository.updateLastUsedAt(session.id(), later);
        repository.updateLastUsedAt(session.id(), NOW.plus(Duration.ofMinutes(5)));
        assertThat(dao.findById(session.id().value()).orElseThrow().lastUsedAt()).isEqualTo(later);

        repository.revoke(session.id(), binay, later);
        repository.updateLastUsedAt(session.id(), later.plusSeconds(60));
        assertThat(dao.findById(session.id().value()).orElseThrow().lastUsedAt()).isEqualTo(later);
    }

    @Test
    void sessionForUnknownAccountIsRejectedByTheDatabase() {
        repository.save(Session.start(AccountId.newId(), ClientInfo.unknown(), NOW));

        assertThatThrownBy(this::flushAndClear).rootCause().hasMessageContaining("fk_sessions_account");
    }

    private AccountId saveAccount(String email) {
        Account account = Account.register(AccountId.newId(), email, new PasswordHash("$2a$12$hash"), "Binay", NOW);
        accounts.save(account);
        return account.id();
    }

    private void flushAndClear() {
        entityManager.flush();
        entityManager.clear();
    }
}