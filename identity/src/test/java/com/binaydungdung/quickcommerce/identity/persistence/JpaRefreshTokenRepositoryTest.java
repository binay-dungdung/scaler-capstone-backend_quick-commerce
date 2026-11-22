package com.binaydungdung.quickcommerce.identity.persistence;

import com.binaydungdung.quickcommerce.identity.api.AccountId;
import com.binaydungdung.quickcommerce.identity.api.ClientInfo;
import com.binaydungdung.quickcommerce.identity.api.SessionId;
import com.binaydungdung.quickcommerce.identity.domain.Account;
import com.binaydungdung.quickcommerce.identity.domain.PasswordHash;
import com.binaydungdung.quickcommerce.identity.domain.RefreshTokenRecord;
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

@Import({JpaRefreshTokenRepository.class, JpaSessionRepository.class, JpaAccountRepository.class})
class JpaRefreshTokenRepositoryTest extends PostgresTestBase {

    private static final Instant NOW = Instant.parse("2026-11-22T10:00:00Z");
    private static final Instant EXPIRES = NOW.plus(Duration.ofDays(30));

    @Autowired
    private JpaRefreshTokenRepository repository;
    @Autowired
    private JpaSessionRepository sessions;
    @Autowired
    private JpaAccountRepository accounts;
    @Autowired
    private EntityManager entityManager;

    private AccountId binay;
    private SessionId session;

    @BeforeEach
    void saveAccountAndSession() {
        binay = saveAccount("binay@example.com");
        session = saveSession(binay);
    }

    @Test
    void savedTokenIsFoundByItsHash() {
        RefreshTokenRecord token = repository.save(RefreshTokenRecord.issue(binay, session, hash('a'), NOW, EXPIRES));
        flushAndClear();

        RefreshTokenRecord found = repository.findByTokenHash(hash('a')).orElseThrow();
        assertThat(found.id()).isEqualTo(token.id());
        assertThat(found.accountId()).isEqualTo(binay);
        assertThat(found.sessionId()).isEqualTo(session);
        assertThat(found.issuedAt()).isEqualTo(NOW);
        assertThat(found.expiresAt()).isEqualTo(EXPIRES);
        assertThat(found.isRevoked()).isFalse();
        assertThat(found.replacedByTokenId()).isNull();
        assertThat(repository.findByTokenHash(hash('b'))).isEmpty();
    }

    @Test
    void tokenCanBeReplacedOnlyOnce() {
        RefreshTokenRecord presented = repository.save(RefreshTokenRecord.issue(binay, session, hash('a'), NOW, EXPIRES));
        flushAndClear();
        RefreshTokenRecord rotated = RefreshTokenRecord.rotateFrom(presented, hash('b'), NOW, EXPIRES);
        RefreshTokenRecord racing = RefreshTokenRecord.rotateFrom(presented, hash('c'), NOW, EXPIRES);

        assertThat(repository.markReplaced(presented.id(), rotated.id())).isTrue();
        repository.save(rotated);
        assertThat(repository.markReplaced(presented.id(), racing.id())).isFalse();
        flushAndClear();

        RefreshTokenRecord stored = repository.findByTokenHash(hash('a')).orElseThrow();
        assertThat(stored.isRevoked()).isTrue();
        assertThat(stored.replacedByTokenId()).isEqualTo(rotated.id());
        assertThat(repository.findByTokenHash(hash('b'))).isPresent();
    }

    @Test
    void revokeAllForSessionLeavesOtherSessionsAlone() {
        SessionId otherSession = saveSession(binay);
        repository.save(RefreshTokenRecord.issue(binay, session, hash('a'), NOW, EXPIRES));
        repository.save(RefreshTokenRecord.issue(binay, session, hash('b'), NOW, EXPIRES));
        repository.save(RefreshTokenRecord.issue(binay, otherSession, hash('c'), NOW, EXPIRES));

        assertThat(repository.revokeAllForSession(session)).isEqualTo(2);
        assertThat(repository.revokeAllForSession(session)).isZero();
        assertThat(repository.findByTokenHash(hash('c')).orElseThrow().isRevoked()).isFalse();
    }

    @Test
    void revokeAllForAccountLeavesOtherAccountsAlone() {
        AccountId other = saveAccount("other@example.com");
        repository.save(RefreshTokenRecord.issue(binay, session, hash('a'), NOW, EXPIRES));
        repository.save(RefreshTokenRecord.issue(binay, saveSession(binay), hash('b'), NOW, EXPIRES));
        repository.save(RefreshTokenRecord.issue(other, saveSession(other), hash('c'), NOW, EXPIRES));

        assertThat(repository.revokeAllForAccount(binay)).isEqualTo(2);
        assertThat(repository.findByTokenHash(hash('c')).orElseThrow().isRevoked()).isFalse();
    }

    @Test
    void sameHashTwiceIsRejectedByTheDatabase() {
        repository.save(RefreshTokenRecord.issue(binay, session, hash('a'), NOW, EXPIRES));
        flushAndClear();

        repository.save(RefreshTokenRecord.issue(binay, session, hash('a'), NOW, EXPIRES));

        assertThatThrownBy(this::flushAndClear).rootCause().hasMessageContaining("uq_refresh_tokens_token_hash");
    }

    @Test
    void tokenForUnknownSessionIsRejectedByTheDatabase() {
        repository.save(RefreshTokenRecord.issue(binay, SessionId.newId(), hash('a'), NOW, EXPIRES));

        assertThatThrownBy(this::flushAndClear).rootCause().hasMessageContaining("fk_refresh_tokens_session");
    }

    private static String hash(char c) {
        return String.valueOf(c).repeat(64);
    }

    private AccountId saveAccount(String email) {
        Account account = Account.register(AccountId.newId(), email, new PasswordHash("$2a$12$hash"), "Binay", NOW);
        accounts.save(account);
        return account.id();
    }

    private SessionId saveSession(AccountId accountId) {
        return sessions.save(Session.start(accountId, ClientInfo.unknown(), NOW)).id();
    }

    private void flushAndClear() {
        entityManager.flush();
        entityManager.clear();
    }
}