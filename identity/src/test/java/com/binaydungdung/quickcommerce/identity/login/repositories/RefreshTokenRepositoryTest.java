package com.binaydungdung.quickcommerce.identity.login.repositories;

import com.binaydungdung.quickcommerce.identity.PostgresTestBase;
import com.binaydungdung.quickcommerce.identity.account.models.Account;
import com.binaydungdung.quickcommerce.identity.account.repositories.AccountRepository;
import com.binaydungdung.quickcommerce.identity.api.login.ClientInfo;
import com.binaydungdung.quickcommerce.identity.login.models.RefreshTokenRecord;
import com.binaydungdung.quickcommerce.identity.login.models.Session;
import com.binaydungdung.quickcommerce.identity.password.models.PasswordHash;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RefreshTokenRepositoryTest extends PostgresTestBase {

    private static final Instant NOW = Instant.parse("2026-11-22T10:00:00Z");
    private static final Instant EXPIRES = NOW.plus(Duration.ofDays(30));

    @Autowired
    private RefreshTokenRepository repository;
    @Autowired
    private SessionRepository sessions;
    @Autowired
    private AccountRepository accounts;
    @Autowired
    private EntityManager entityManager;

    private UUID binay;
    private UUID session;

    @BeforeEach
    void saveAccountAndSession() {
        binay = saveAccount("binay@example.com");
        session = saveSession(binay);
    }

    @Test
    void findByTokenHashShouldReturnSavedToken() {
        RefreshTokenRecord token = repository.save(RefreshTokenRecord.issue(binay, session, hash('a'), NOW, EXPIRES));
        flushAndClear();

        RefreshTokenRecord found = repository.findByTokenHash(hash('a')).orElseThrow();
        assertThat(found.getId()).isEqualTo(token.getId());
        assertThat(found.getAccountId()).isEqualTo(binay);
        assertThat(found.getSessionId()).isEqualTo(session);
        assertThat(found.getIssuedAt()).isEqualTo(NOW);
        assertThat(found.getExpiresAt()).isEqualTo(EXPIRES);
        assertThat(found.isRevoked()).isFalse();
        assertThat(found.getReplacedByTokenId()).isNull();
        assertThat(repository.findByTokenHash(hash('b'))).isEmpty();
    }

    @Test
    void markReplacedWhenAlreadyReplacedShouldChangeNothing() {
        RefreshTokenRecord presented = repository.save(RefreshTokenRecord.issue(binay, session, hash('a'), NOW, EXPIRES));
        flushAndClear();
        RefreshTokenRecord rotated = RefreshTokenRecord.rotateFrom(presented, hash('b'), NOW, EXPIRES);
        RefreshTokenRecord racing = RefreshTokenRecord.rotateFrom(presented, hash('c'), NOW, EXPIRES);

        assertThat(repository.markReplaced(presented.getId(), rotated.getId())).isOne();
        repository.save(rotated);
        assertThat(repository.markReplaced(presented.getId(), racing.getId())).isZero();
        flushAndClear();

        RefreshTokenRecord stored = repository.findByTokenHash(hash('a')).orElseThrow();
        assertThat(stored.isRevoked()).isTrue();
        assertThat(stored.getReplacedByTokenId()).isEqualTo(rotated.getId());
        assertThat(repository.findByTokenHash(hash('b'))).isPresent();
    }

    @Test
    void revokeAllForSessionShouldLeaveOtherSessionsAlone() {
        UUID otherSession = saveSession(binay);
        repository.save(RefreshTokenRecord.issue(binay, session, hash('a'), NOW, EXPIRES));
        repository.save(RefreshTokenRecord.issue(binay, session, hash('b'), NOW, EXPIRES));
        repository.save(RefreshTokenRecord.issue(binay, otherSession, hash('c'), NOW, EXPIRES));

        assertThat(repository.revokeAllForSession(session)).isEqualTo(2);
        assertThat(repository.revokeAllForSession(session)).isZero();
        assertThat(repository.findByTokenHash(hash('c')).orElseThrow().isRevoked()).isFalse();
    }

    @Test
    void revokeAllForAccountShouldLeaveOtherAccountsAlone() {
        UUID other = saveAccount("other@example.com");
        repository.save(RefreshTokenRecord.issue(binay, session, hash('a'), NOW, EXPIRES));
        repository.save(RefreshTokenRecord.issue(binay, saveSession(binay), hash('b'), NOW, EXPIRES));
        repository.save(RefreshTokenRecord.issue(other, saveSession(other), hash('c'), NOW, EXPIRES));

        assertThat(repository.revokeAllForAccount(binay)).isEqualTo(2);
        assertThat(repository.findByTokenHash(hash('c')).orElseThrow().isRevoked()).isFalse();
    }

    @Test
    void saveWhenHashIsTakenShouldBeRejectedByDatabase() {
        repository.save(RefreshTokenRecord.issue(binay, session, hash('a'), NOW, EXPIRES));
        flushAndClear();

        repository.save(RefreshTokenRecord.issue(binay, session, hash('a'), NOW, EXPIRES));

        assertThatThrownBy(this::flushAndClear).rootCause().hasMessageContaining("uq_refresh_tokens_token_hash");
    }

    @Test
    void saveWhenSessionIsUnknownShouldBeRejectedByDatabase() {
        repository.save(RefreshTokenRecord.issue(binay, UUID.randomUUID(), hash('a'), NOW, EXPIRES));

        assertThatThrownBy(this::flushAndClear).rootCause().hasMessageContaining("fk_refresh_tokens_session");
    }

    private static String hash(char c) {
        return String.valueOf(c).repeat(64);
    }

    private UUID saveAccount(String email) {
        return accounts.save(Account.register(email, new PasswordHash("$2a$12$hash"), "Binay", NOW)).getId();
    }

    private UUID saveSession(UUID accountId) {
        return sessions.save(Session.start(accountId, ClientInfo.unknown(), NOW)).getId();
    }

    private void flushAndClear() {
        entityManager.flush();
        entityManager.clear();
    }
}