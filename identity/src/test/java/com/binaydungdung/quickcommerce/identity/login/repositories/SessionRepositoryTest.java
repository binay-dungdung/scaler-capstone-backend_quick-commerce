package com.binaydungdung.quickcommerce.identity.login.repositories;

import com.binaydungdung.quickcommerce.identity.PostgresTestBase;
import com.binaydungdung.quickcommerce.identity.account.models.Account;
import com.binaydungdung.quickcommerce.identity.account.repositories.AccountRepository;
import com.binaydungdung.quickcommerce.identity.api.login.ClientInfo;
import com.binaydungdung.quickcommerce.identity.login.models.Session;
import com.binaydungdung.quickcommerce.identity.password.models.PasswordHash;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SessionRepositoryTest extends PostgresTestBase {

    private static final Instant NOW = Instant.parse("2026-11-22T10:00:00Z");

    @Autowired
    private SessionRepository repository;
    @Autowired
    private AccountRepository accounts;
    @Autowired
    private EntityManager entityManager;

    private UUID binay;

    @BeforeEach
    void saveAccount() {
        binay = saveAccount("binay@example.com");
    }

    @Test
    void findByIdShouldReturnSessionWithClientDetails() {
        Session session = repository.save(Session.start(binay, new ClientInfo("Firefox/133", "203.0.113.7"), NOW));
        flushAndClear();

        Session found = repository.findById(session.getId()).orElseThrow();
        assertThat(found.getAccountId()).isEqualTo(binay);
        assertThat(found.getUserAgent()).isEqualTo("Firefox/133");
        assertThat(found.getIpAddress()).isEqualTo("203.0.113.7");
        assertThat(found.getCreatedAt()).isEqualTo(NOW);
        assertThat(found.getLastUsedAt()).isEqualTo(NOW);
        assertThat(found.getRevokedAt()).isNull();
        assertThat(repository.isActive(session.getId())).isTrue();
        assertThat(repository.isActive(UUID.randomUUID())).isFalse();
    }

    @Test
    void revokeShouldMatchOnlyOwningAccountAndActiveSession() {
        UUID other = saveAccount("other@example.com");
        Session session = repository.save(Session.start(binay, ClientInfo.unknown(), NOW));
        flushAndClear();

        assertThat(repository.revoke(session.getId(), other, NOW.plusSeconds(60))).isZero();
        assertThat(repository.isActive(session.getId())).isTrue();

        assertThat(repository.revoke(session.getId(), binay, NOW.plusSeconds(60))).isOne();
        assertThat(repository.isActive(session.getId())).isFalse();
        assertThat(repository.revoke(session.getId(), binay, NOW.plusSeconds(120))).isZero();
        assertThat(repository.findById(session.getId()).orElseThrow().getRevokedAt()).isEqualTo(NOW.plusSeconds(60));
    }

    @Test
    void revokeAllForAccountShouldCountOnlyActiveSessionsOfAccount() {
        UUID other = saveAccount("other@example.com");
        repository.save(Session.start(binay, ClientInfo.unknown(), NOW));
        repository.save(Session.start(binay, ClientInfo.unknown(), NOW));
        Session alreadyRevoked = repository.save(Session.start(binay, ClientInfo.unknown(), NOW));
        Session otherSession = repository.save(Session.start(other, ClientInfo.unknown(), NOW));
        repository.revoke(alreadyRevoked.getId(), binay, NOW);

        assertThat(repository.revokeAllForAccount(binay, NOW.plusSeconds(60))).isEqualTo(2);
        assertThat(repository.isActive(otherSession.getId())).isTrue();
    }

    @Test
    void updateLastUsedAtShouldOnlyMoveForwardAndIgnoreRevokedSessions() {
        Session session = repository.save(Session.start(binay, ClientInfo.unknown(), NOW));
        Instant later = NOW.plus(Duration.ofMinutes(10));

        repository.updateLastUsedAt(session.getId(), later);
        repository.updateLastUsedAt(session.getId(), NOW.plus(Duration.ofMinutes(5)));
        assertThat(repository.findById(session.getId()).orElseThrow().getLastUsedAt()).isEqualTo(later);

        repository.revoke(session.getId(), binay, later);
        repository.updateLastUsedAt(session.getId(), later.plusSeconds(60));
        assertThat(repository.findById(session.getId()).orElseThrow().getLastUsedAt()).isEqualTo(later);
    }

    @Test
    void findActiveIdsMostRecentFirstShouldListMostRecentlyUsedFirst() {
        UUID other = saveAccount("other@example.com");
        Session phone = repository.save(Session.start(binay, ClientInfo.unknown(), NOW));
        Session laptop = repository.save(Session.start(binay, ClientInfo.unknown(), NOW.plusSeconds(60)));
        Session tablet = repository.save(Session.start(binay, ClientInfo.unknown(), NOW.plusSeconds(120)));
        Session loggedOut = repository.save(Session.start(binay, ClientInfo.unknown(), NOW.plusSeconds(180)));
        repository.save(Session.start(other, ClientInfo.unknown(), NOW.plusSeconds(240)));
        flushAndClear();
        repository.updateLastUsedAt(phone.getId(), NOW.plusSeconds(300));
        repository.revoke(loggedOut.getId(), binay, NOW.plusSeconds(300));

        List<UUID> active = repository.findActiveIdsMostRecentFirst(binay);

        assertThat(active).containsExactly(phone.getId(), tablet.getId(), laptop.getId());
    }

    @Test
    void saveWhenAccountIsUnknownShouldBeRejectedByDatabase() {
        repository.save(Session.start(UUID.randomUUID(), ClientInfo.unknown(), NOW));

        assertThatThrownBy(this::flushAndClear).rootCause().hasMessageContaining("fk_sessions_account");
    }

    private UUID saveAccount(String email) {
        return accounts.save(Account.register(email, new PasswordHash("$2a$12$hash"), "Binay", NOW)).getId();
    }

    private void flushAndClear() {
        entityManager.flush();
        entityManager.clear();
    }
}