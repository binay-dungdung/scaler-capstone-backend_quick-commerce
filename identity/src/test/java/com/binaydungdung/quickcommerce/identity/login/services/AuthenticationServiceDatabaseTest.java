package com.binaydungdung.quickcommerce.identity.login.services;

import com.binaydungdung.quickcommerce.identity.account.models.Account;
import com.binaydungdung.quickcommerce.identity.account.repositories.AccountRepository;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.identity.api.login.AuthenticationFailure;
import com.binaydungdung.quickcommerce.identity.api.login.AuthenticationService;
import com.binaydungdung.quickcommerce.identity.api.login.ClientInfo;
import com.binaydungdung.quickcommerce.identity.api.login.LoginCommand;
import com.binaydungdung.quickcommerce.identity.api.login.RefreshCommand;
import com.binaydungdung.quickcommerce.identity.api.login.SessionId;
import com.binaydungdung.quickcommerce.identity.api.login.TokenPair;
import com.binaydungdung.quickcommerce.identity.api.registration.AccountRegistered;
import com.binaydungdung.quickcommerce.identity.api.registration.RegisterAccountCommand;
import com.binaydungdung.quickcommerce.identity.password.models.PasswordHash;
import com.binaydungdung.quickcommerce.identity.token.services.TokenIssuer;
import com.binaydungdung.quickcommerce.shared.audit.AuditActor;
import com.binaydungdung.quickcommerce.shared.audit.AuditRecorded;
import com.binaydungdung.quickcommerce.shared.audit.AuditTarget;
import com.binaydungdung.quickcommerce.shared.domain.events.DomainEvent;
import com.binaydungdung.quickcommerce.shared.domain.events.DomainEventPublisher;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import com.binaydungdung.quickcommerce.shared.testing.TestPostgres;
import com.binaydungdung.quickcommerce.shared.testing.TestRedis;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;

/**
 * Runs the service against real Postgres. The race tests keep the first request's transaction open until the
 * second request is blocked on the same row, which forces the interleaving each race needs on every run. An account
 * can have at most two active sessions here.
 */
@SpringBootTest(properties = {
        "identity.password.bcrypt-strength=10",
        "identity.sessions.max-active-per-account=2",
        "identity.jwt.issuer=https://auth.binaydungdung.test",
        "identity.jwt.audience=quick-commerce-api"
})
class AuthenticationServiceDatabaseTest {

    private static final ClientInfo PHONE = new ClientInfo("QuickCommerce-Android/3.2", "203.0.113.7");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        TestPostgres.register(registry, "notification", "identity");
        TestRedis.register(registry);
        registry.add("identity.jwt.signing-keys[0].key-id", () -> "test-key");
        registry.add("identity.jwt.signing-keys[0].private-key", AuthenticationServiceDatabaseTest::newPrivateKeyPem);
    }

    @Autowired
    private AuthenticationService service;
    @Autowired
    private AccountRepository accounts;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @Autowired
    private RecordingEventPublisher events;
    @Autowired
    private StringRedisTemplate redis;
    @MockitoSpyBean
    private TokenIssuer tokenIssuer;

    private final ExecutorService secondRequest = Executors.newSingleThreadExecutor();

    @AfterEach
    void cleanUp() {
        secondRequest.shutdownNow();
        jdbc.update("TRUNCATE identity.accounts CASCADE");
        redis.delete(redis.keys("identity:session-status:*"));
        events.clear();
    }

    @Test
    void registerWhenLaterStepFailsShouldLeaveNothingBehind() {
        doThrow(new IllegalStateException("signing failed")).when(tokenIssuer).issueAccessToken(any(), any());

        assertThatThrownBy(() -> service.register(
                new RegisterAccountCommand("binay@example.com", "long-enough", "Binay", PHONE)))
                .hasMessage("signing failed");

        assertThat(count("identity.accounts")).isZero();
        assertThat(count("identity.sessions")).isZero();
        assertThat(count("identity.refresh_tokens")).isZero();
    }

    @Test
    void refreshWhenLaterStepFailsShouldKeepOldTokenUsable() {
        TokenPair registered = successOf(service.register(
                new RegisterAccountCommand("binay@example.com", "long-enough", "Binay", PHONE)));
        RefreshCommand refresh = new RefreshCommand(registered.refreshToken());
        doThrow(new IllegalStateException("signing failed")).when(tokenIssuer).issueAccessToken(any(), any());

        assertThatThrownBy(() -> service.refresh(refresh)).hasMessage("signing failed");

        assertThat(count("identity.refresh_tokens")).isOne();
        assertThat(count("identity.refresh_tokens WHERE NOT revoked")).isOne();
        reset(tokenIssuer);
        successOf(service.refresh(refresh));
    }

    @Test
    void registerShouldSaveAccountSessionAndTokenTogether() {
        successOf(service.register(new RegisterAccountCommand("binay@example.com", "long-enough", "Binay", PHONE)));

        assertThat(count("identity.accounts")).isOne();
        assertThat(count("identity.sessions")).isOne();
        assertThat(count("identity.refresh_tokens")).isOne();
        assertThat(events.published()).hasSize(2);
        assertThat(events.published().get(0)).isInstanceOf(AccountRegistered.class);
        assertThat(audited()).containsExactly("account.registered");
    }

    @Test
    void loginShouldWriteSuccessAndFailureOfExistingAccountToAuditLog() {
        successOf(service.register(new RegisterAccountCommand("binay@example.com", "long-enough", "Binay", PHONE)));
        events.clear();

        service.login(new LoginCommand("binay@example.com", "wrong-password", PHONE));
        service.login(new LoginCommand("someone-else@example.com", "long-enough", PHONE));
        successOf(service.login(new LoginCommand("binay@example.com", "long-enough", PHONE)));

        assertThat(audited()).containsExactly("account.login-failed", "account.logged-in");
        List<AuditRecorded> records = events.published().stream().map(AuditRecorded.class::cast).toList();
        UUID accountId = accounts.findByEmail("binay@example.com").orElseThrow().getId();
        assertThat(records).extracting(AuditRecorded::target).containsOnly(AuditTarget.of("account", accountId));
        assertThat(records.get(0).actor()).isEqualTo(AuditActor.system());
        assertThat(records.get(1).actor()).isEqualTo(AuditActor.account(accountId));
        assertThat(records.get(0).details()).isEqualTo(Map.of("reason", "wrong-password"));
        assertThat(records.get(1).details()).isEqualTo(Map.of("method", "password"));
    }

    @Test
    void registerWhenEmailRaceIsLostShouldReturnEmailAlreadyRegistered() throws Exception {
        Future<Result<TokenPair, AuthenticationFailure>> second = inOpenTransaction(() -> {
            accounts.saveAndFlush(Account.register("binay@example.com", new PasswordHash("$2a$10$hash"), "Binay",
                    Instant.now()));
            return secondRequest.submit(() -> service.register(
                    new RegisterAccountCommand("Binay@Example.com", "long-enough", "Binay", PHONE)));
        });

        assertThat(failureOf(second.get(10, TimeUnit.SECONDS)))
                .isEqualTo(new AuthenticationFailure.EmailAlreadyRegistered("binay@example.com"));
        assertThat(count("identity.accounts")).isOne();
        assertThat(count("identity.sessions")).isZero();
        assertThat(count("identity.refresh_tokens")).isZero();
        assertThat(events.published()).isEmpty();
    }

    @Test
    void refreshWhenSameTokenUsedTwiceAtOnceShouldWaitAndEndSession() throws Exception {
        TokenPair registered = successOf(service.register(
                new RegisterAccountCommand("binay@example.com", "long-enough", "Binay", PHONE)));
        RefreshCommand sameToken = new RefreshCommand(registered.refreshToken());

        Future<Result<TokenPair, AuthenticationFailure>> second = inOpenTransaction(() -> {
            successOf(service.refresh(sameToken));
            return secondRequest.submit(() -> service.refresh(sameToken));
        });

        assertThat(failureOf(second.get(10, TimeUnit.SECONDS)))
                .isInstanceOf(AuthenticationFailure.RefreshTokenReuseDetected.class);
        assertThat(count("identity.refresh_tokens")).isEqualTo(2);
        assertThat(count("identity.refresh_tokens WHERE NOT revoked")).isZero();
        assertThat(count("identity.sessions WHERE revoked_at IS NULL")).isZero();
    }

    @Test
    void isActiveWhenFirstCheckShouldReadDatabaseAndCacheAnswer() {
        successOf(service.register(new RegisterAccountCommand("binay@example.com", "long-enough", "Binay", PHONE)));
        UUID sessionId = onlySession().get("id");

        assertThat(service.isSessionActive(new SessionId(sessionId))).isTrue();

        assertThat(cachedStatus(sessionId)).isEqualTo("active");
    }

    @Test
    void logoutShouldMarkSessionEndedInRedisOnlyAfterCommit() {
        successOf(service.register(new RegisterAccountCommand("binay@example.com", "long-enough", "Binay", PHONE)));
        Map<String, UUID> session = onlySession();
        UUID sessionId = session.get("id");
        service.isSessionActive(new SessionId(sessionId));

        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            service.logout(new AccountId(session.get("account_id")), new SessionId(sessionId));
            assertThat(cachedStatus(sessionId)).isEqualTo("active");
        });

        assertThat(cachedStatus(sessionId)).isEqualTo("ended");
        assertThat(service.isSessionActive(new SessionId(sessionId))).isFalse();
    }

    @Test
    void logoutWhenRolledBackShouldLeaveSessionActiveInRedis() {
        successOf(service.register(new RegisterAccountCommand("binay@example.com", "long-enough", "Binay", PHONE)));
        Map<String, UUID> session = onlySession();
        UUID sessionId = session.get("id");

        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            service.logout(new AccountId(session.get("account_id")), new SessionId(sessionId));
            status.setRollbackOnly();
        });

        assertThat(cachedStatus(sessionId)).isNull();
        assertThat(service.isSessionActive(new SessionId(sessionId))).isTrue();
    }

    @Test
    void revokeAllSessionsShouldMarkEverySessionEndedInRedis() {
        successOf(service.register(new RegisterAccountCommand("binay@example.com", "long-enough", "Binay", PHONE)));
        successOf(service.login(new LoginCommand("binay@example.com", "long-enough", PHONE)));
        List<UUID> sessionIds = jdbc.queryForList("SELECT id FROM identity.sessions", UUID.class);
        UUID accountId = jdbc.queryForObject("SELECT id FROM identity.accounts", UUID.class);
        sessionIds.forEach(id -> service.isSessionActive(new SessionId(id)));

        service.revokeAllSessions(new AccountId(accountId));

        assertThat(sessionIds).hasSize(2).allSatisfy(id -> assertThat(cachedStatus(id)).isEqualTo("ended"));
    }

    @Test
    void loginWhenPastCapShouldEndLeastRecentlyUsedSession() {
        TokenPair phone = successOf(service.register(
                new RegisterAccountCommand("binay@example.com", "long-enough", "Binay", PHONE)));
        successOf(service.login(new LoginCommand("binay@example.com", "long-enough", PHONE)));
        UUID laptop = jdbc.queryForObject(
                "SELECT id FROM identity.sessions ORDER BY created_at DESC LIMIT 1", UUID.class);
        successOf(service.refresh(new RefreshCommand(phone.refreshToken())));

        successOf(service.login(new LoginCommand("binay@example.com", "long-enough", PHONE)));

        assertThat(count("identity.sessions WHERE revoked_at IS NULL")).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT revoked_at IS NOT NULL FROM identity.sessions WHERE id = ?",
                Boolean.class, laptop)).isTrue();
        assertThat(count("identity.refresh_tokens WHERE NOT revoked AND session_id = '" + laptop + "'")).isZero();
        assertThat(cachedStatus(laptop)).isEqualTo("ended");
    }

    @Test
    void loginWhenTwoAtOnceShouldStillKeepAccountAtCap() throws Exception {
        successOf(service.register(new RegisterAccountCommand("binay@example.com", "long-enough", "Binay", PHONE)));
        LoginCommand login = new LoginCommand("binay@example.com", "long-enough", PHONE);

        Future<Result<TokenPair, AuthenticationFailure>> second = inOpenTransaction(() -> {
            successOf(service.login(login));
            return secondRequest.submit(() -> service.login(login));
        });

        successOf(second.get(10, TimeUnit.SECONDS));
        assertThat(count("identity.sessions")).isEqualTo(3);
        assertThat(count("identity.sessions WHERE revoked_at IS NULL")).isEqualTo(2);
    }

    private Map<String, UUID> onlySession() {
        return jdbc.queryForObject("SELECT id, account_id FROM identity.sessions", (row, rowNumber) -> Map.of(
                "id", row.getObject("id", UUID.class),
                "account_id", row.getObject("account_id", UUID.class)));
    }

    private String cachedStatus(UUID sessionId) {
        return redis.opsForValue().get("identity:session-status:" + sessionId);
    }

    /**
     * Runs the first request in a transaction, starts the second request, and commits only once the second
     * request is waiting for a lock the first one holds.
     */
    private <T> T inOpenTransaction(FirstRequest<T> firstRequest) {
        return new TransactionTemplate(transactionManager).execute(status -> {
            try {
                T result = firstRequest.run();
                awaitBlockedQuery();
                return result;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        });
    }

    private void awaitBlockedQuery() throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (jdbc.queryForObject("SELECT count(*) FROM pg_locks WHERE NOT granted", Integer.class) == 0) {
            if (System.nanoTime() > deadline) {
                throw new AssertionError("the second request never waited for the first one's lock");
            }
            Thread.sleep(20);
        }
    }

    private long count(String tableAndCondition) {
        return jdbc.queryForObject("SELECT count(*) FROM " + tableAndCondition, Long.class);
    }

    private static TokenPair successOf(Result<TokenPair, AuthenticationFailure> result) {
        TokenPair tokens = result.fold(value -> value, reason -> null);
        assertThat(tokens).as("expected success but got %s", result).isNotNull();
        return tokens;
    }

    private static AuthenticationFailure failureOf(Result<TokenPair, AuthenticationFailure> result) {
        AuthenticationFailure failure = result.fold(value -> null, reason -> reason);
        assertThat(failure).as("expected failure but got %s", result).isNotNull();
        return failure;
    }

    private static String newPrivateKeyPem() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            String base64 = Base64.getMimeEncoder(64, new byte[]{'\n'})
                    .encodeToString(generator.generateKeyPair().getPrivate().getEncoded());
            return "-----BEGIN PRIVATE KEY-----\n" + base64 + "\n-----END PRIVATE KEY-----\n";
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    @FunctionalInterface
    private interface FirstRequest<T> {
        T run() throws InterruptedException;
    }

    @TestConfiguration
    static class TestBeans {

        @Bean
        Clock clock() {
            return Clock.systemUTC();
        }

        @Bean
        RecordingEventPublisher events() {
            return new RecordingEventPublisher();
        }
    }

    private List<String> audited() {
        return events.published().stream()
                .filter(AuditRecorded.class::isInstance)
                .map(event -> ((AuditRecorded) event).action())
                .toList();
    }

    static class RecordingEventPublisher implements DomainEventPublisher {

        private final List<DomainEvent> published = new CopyOnWriteArrayList<>();

        @Override
        public void publish(DomainEvent event) {
            published.add(event);
        }

        List<DomainEvent> published() {
            return published;
        }

        void clear() {
            published.clear();
        }
    }
}