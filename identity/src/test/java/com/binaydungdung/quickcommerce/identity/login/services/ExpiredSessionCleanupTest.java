package com.binaydungdung.quickcommerce.identity.login.services;

import com.binaydungdung.quickcommerce.identity.account.models.Account;
import com.binaydungdung.quickcommerce.identity.account.repositories.AccountRepository;
import com.binaydungdung.quickcommerce.identity.api.login.ClientInfo;
import com.binaydungdung.quickcommerce.identity.login.models.RefreshTokenRecord;
import com.binaydungdung.quickcommerce.identity.login.models.Session;
import com.binaydungdung.quickcommerce.identity.login.repositories.RefreshTokenRepository;
import com.binaydungdung.quickcommerce.identity.login.repositories.SessionRepository;
import com.binaydungdung.quickcommerce.identity.login.services.ExpiredSessionCleanup.Deleted;
import com.binaydungdung.quickcommerce.identity.password.models.PasswordHash;
import com.binaydungdung.quickcommerce.shared.testing.TestPostgres;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Runs against real Postgres, because the cleanup is three native DELETE statements. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class ExpiredSessionCleanupTest {

    private static final Instant NOW = Instant.parse("2026-11-27T10:00:00Z");
    private static final Duration KEEP_FOR = Duration.ofDays(7);
    private static final Duration REFRESH_TOKEN_TTL = Duration.ofDays(30);

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        TestPostgres.register(registry, "identity");
    }

    @Autowired
    private AccountRepository accounts;
    @Autowired
    private SessionRepository sessions;
    @Autowired
    private RefreshTokenRepository refreshTokens;
    @Autowired
    private EntityManager entityManager;

    private UUID binay;
    private int tokenCount;

    @BeforeEach
    void saveAccount() {
        binay = accounts.save(Account.register("binay@example.com", new PasswordHash("$2a$12$hash"), "Binay",
                NOW.minus(Duration.ofDays(90)))).getId();
    }

    @Test
    void deleteExpiredWhenSessionEndedBeforeKeepForShouldDeleteWithTokens() {
        Session old = endedSession(NOW.minus(Duration.ofDays(8)));
        Session recent = endedSession(NOW.minus(Duration.ofDays(6)));

        Deleted deleted = cleanup(100).deleteExpired();

        assertThat(deleted).isEqualTo(new Deleted(1, 0));
        assertThat(sessions.existsById(old.getId())).isFalse();
        assertThat(sessions.existsById(recent.getId())).isTrue();
        assertThat(tokensOf(old)).isZero();
        assertThat(tokensOf(recent)).isOne();
    }

    @Test
    void deleteExpiredWhenLastTokenExpiredBeforeKeepForShouldDeleteSession() {
        Session abandoned = usedSession(NOW.minus(REFRESH_TOKEN_TTL).minus(Duration.ofDays(8)));
        Session recentlyExpired = usedSession(NOW.minus(REFRESH_TOKEN_TTL).minus(Duration.ofDays(6)));
        Session inUse = usedSession(NOW.minus(Duration.ofHours(1)));

        Deleted deleted = cleanup(100).deleteExpired();

        assertThat(deleted).isEqualTo(new Deleted(1, 0));
        assertThat(sessions.existsById(abandoned.getId())).isFalse();
        assertThat(sessions.existsById(recentlyExpired.getId())).isTrue();
        assertThat(sessions.existsById(inUse.getId())).isTrue();
    }

    @Test
    void deleteExpiredWhenSessionInUseShouldDeleteOnlyOldTokens() {
        Instant startedAt = NOW.minus(Duration.ofDays(45));
        Session phone = sessions.save(Session.start(binay, ClientInfo.unknown(), startedAt));
        RefreshTokenRecord expiredLongAgo = token(phone, startedAt);
        RefreshTokenRecord expiredRecently = token(phone, NOW.minus(Duration.ofDays(35)));
        RefreshTokenRecord current = token(phone, NOW.minus(Duration.ofDays(1)));
        flushAndClear();
        sessions.updateLastUsedAt(phone.getId(), NOW.minus(Duration.ofDays(1)));

        Deleted deleted = cleanup(100).deleteExpired();

        assertThat(deleted).isEqualTo(new Deleted(0, 1));
        assertThat(sessions.existsById(phone.getId())).isTrue();
        assertThat(refreshTokens.existsById(expiredLongAgo.getId())).isFalse();
        assertThat(refreshTokens.existsById(expiredRecently.getId())).isTrue();
        assertThat(refreshTokens.existsById(current.getId())).isTrue();
    }

    @Test
    void deleteExpiredWhenMoreThanOneBatchShouldDeleteAllInOneRun() {
        for (int i = 0; i < 5; i++) {
            endedSession(NOW.minus(Duration.ofDays(10)));
        }

        Deleted deleted = cleanup(2).deleteExpired();

        assertThat(deleted).isEqualTo(new Deleted(5, 0));
        assertThat(sessions.count()).isZero();
        assertThat(refreshTokens.count()).isZero();
    }

    @Test
    void deleteExpiredWhenEverythingUsableShouldDeleteNothing() {
        usedSession(NOW.minus(Duration.ofDays(2)));

        assertThat(cleanup(100).deleteExpired()).isEqualTo(new Deleted(0, 0));
        assertThat(sessions.count()).isOne();
    }

    private ExpiredSessionCleanup cleanup(int batchSize) {
        return new ExpiredSessionCleanup(sessions, refreshTokens, KEEP_FOR, batchSize,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    /** A session that was logged out at {@code endedAt}, with the refresh token it had then. */
    private Session endedSession(Instant endedAt) {
        Instant startedAt = endedAt.minus(Duration.ofHours(1));
        Session session = sessions.save(Session.start(binay, ClientInfo.unknown(), startedAt));
        token(session, startedAt);
        flushAndClear();
        sessions.revoke(session.getId(), binay, endedAt);
        return session;
    }

    /** A session that was never ended, last refreshed at {@code lastUsedAt}. */
    private Session usedSession(Instant lastUsedAt) {
        Session session = sessions.save(Session.start(binay, ClientInfo.unknown(), lastUsedAt));
        token(session, lastUsedAt);
        flushAndClear();
        return session;
    }

    private RefreshTokenRecord token(Session session, Instant issuedAt) {
        String hash = "%064d".formatted(++tokenCount);
        return refreshTokens.save(RefreshTokenRecord.issue(binay, session.getId(), hash, issuedAt,
                issuedAt.plus(REFRESH_TOKEN_TTL)));
    }

    private long tokensOf(Session session) {
        return refreshTokens.findAll().stream()
                .filter(token -> token.getSessionId().equals(session.getId()))
                .count();
    }

    private void flushAndClear() {
        entityManager.flush();
        entityManager.clear();
    }
}