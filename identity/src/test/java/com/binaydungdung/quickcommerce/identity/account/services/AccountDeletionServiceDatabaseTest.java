package com.binaydungdung.quickcommerce.identity.account.services;

import com.binaydungdung.quickcommerce.identity.api.account.AccountDeleted;
import com.binaydungdung.quickcommerce.identity.api.account.AccountDeletionBlocker;
import com.binaydungdung.quickcommerce.identity.api.account.AccountDeletionFailure;
import com.binaydungdung.quickcommerce.identity.api.account.AccountDeletionListener;
import com.binaydungdung.quickcommerce.identity.api.account.AccountDeletionService;
import com.binaydungdung.quickcommerce.identity.api.account.AccountDetails;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.identity.api.account.AccountService;
import com.binaydungdung.quickcommerce.identity.api.account.ChangeRoleCommand;
import com.binaydungdung.quickcommerce.identity.api.account.Role;
import com.binaydungdung.quickcommerce.identity.api.account.RoleChangeFailure;
import com.binaydungdung.quickcommerce.identity.api.account.RoleListener;
import com.binaydungdung.quickcommerce.identity.api.login.AuthenticationService;
import com.binaydungdung.quickcommerce.identity.api.login.ClientInfo;
import com.binaydungdung.quickcommerce.identity.api.login.SessionId;
import com.binaydungdung.quickcommerce.identity.api.login.TokenPair;
import com.binaydungdung.quickcommerce.identity.api.registration.RegisterAccountCommand;
import com.binaydungdung.quickcommerce.shared.audit.AuditActor;
import com.binaydungdung.quickcommerce.shared.audit.AuditRecorded;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import com.binaydungdung.quickcommerce.shared.testing.RecordingEventPublisher;
import com.binaydungdung.quickcommerce.shared.testing.TestPostgres;
import com.binaydungdung.quickcommerce.shared.testing.TestRedis;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Deleting accounts on a real database, with real sessions and codes, so the test can see what is left of an account
 * afterwards. Other modules' listeners are mocks here; the server's tests run the real ones.
 */
@DirtiesContext
@SpringBootTest(properties = {
        "identity.password.bcrypt-strength=10",
        "identity.jwt.issuer=https://auth.binaydungdung.test",
        "identity.jwt.audience=quick-commerce-api"
})
class AccountDeletionServiceDatabaseTest {

    private static final ClientInfo PHONE = new ClientInfo("QuickCommerce-Android/3.2", "203.0.113.7");
    private static final AccountId ADMIN = new AccountId(UUID.fromString("4c2f8d61-0b6e-4a8e-9a57-2f0d3c8b1e01"));

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        TestPostgres.register(registry, "notification", "identity");
        TestRedis.register(registry);
        registry.add("identity.jwt.signing-keys[0].key-id", () -> "test-key");
        registry.add("identity.jwt.signing-keys[0].private-key",
                AccountDeletionServiceDatabaseTest::newPrivateKeyPem);
    }

    @Autowired
    private AccountDeletionService deletionService;
    @Autowired
    private AccountService accountService;
    @Autowired
    private AuthenticationService authenticationService;
    @Autowired
    private RecordingEventPublisher events;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private StringRedisTemplate redis;
    @MockitoBean
    private RoleListener roleListener;
    @MockitoBean
    private AccountDeletionListener deletionListener;

    @BeforeEach
    void setUp() {
        when(deletionListener.checkDeletion(any())).thenReturn(Optional.empty());
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("TRUNCATE identity.accounts CASCADE");
        jdbc.update("DELETE FROM notification.email_outbox");
        redis.delete(redis.keys("identity:session-status:*"));
        events.clear();
    }

    @Test
    void deleteOwnAccountShouldEmptyRowEndSessionsAndEmailGoodbye() {
        AccountId binay = register("binay@example.com");
        jdbc.update("UPDATE identity.accounts SET mobile_number = '+919876543210', mobile_number_verified_at = now() "
                + "WHERE id = ?", binay.value());
        SessionId session = onlySession(binay);
        events.clear();

        AccountDetails deleted = success(deletionService.deleteOwnAccount(binay, session));

        assertThat(deleted.deleted()).isTrue();
        assertThat(deleted.email()).isNull();
        assertThat(deleted.mobileNumber()).isNull();
        assertThat(deleted.displayName()).isEqualTo("Deleted account");
        assertThat(deleted.roles()).isEmpty();
        Map<String, Object> row = jdbc.queryForMap("SELECT * FROM identity.accounts WHERE id = ?", binay.value());
        assertThat(row.get("status")).isEqualTo("DELETED");
        assertThat(row.get("password_hash")).isNull();
        assertThat(row.get("deleted_at")).isNotNull();
        assertThat(count("identity.sessions")).isZero();
        assertThat(count("identity.refresh_tokens")).isZero();
        assertThat(count("identity.account_roles")).isZero();
        assertThat(authenticationService.isSessionActive(session)).isFalse();
        assertThat(jdbc.queryForList("SELECT subject FROM notification.email_outbox WHERE recipient = ?",
                String.class, "binay@example.com")).contains("Your Quick Commerce account was deleted");
        verify(deletionListener).accountDeleted(binay);
        assertThat(events.published(AccountDeleted.class)).singleElement()
                .satisfies(event -> assertThat(event.deletedBy()).isEqualTo(binay.value()));
        assertThat(events.published(AuditRecorded.class)).extracting(AuditRecorded::action)
                .containsExactly("account.sessions-ended", "account.deleted");
        AuditRecorded record = events.published(AuditRecorded.class).get(1);
        assertThat(record.actor()).isEqualTo(AuditActor.account(binay.value()));
        assertThat(record.details()).isEqualTo(Map.of("by", "self"));
    }

    @Test
    void deleteOwnAccountShouldFreeEmailToSignUpAgain() {
        AccountId binay = register("binay@example.com");
        success(deletionService.deleteOwnAccount(binay, onlySession(binay)));

        AccountId again = register("binay@example.com");

        assertThat(again).isNotEqualTo(binay);
        assertThat(accountService.findAccount(binay).orElseThrow().deleted()).isTrue();
    }

    @Test
    void deleteOwnAccountWhenLoginIsOlderThanTenMinutesShouldRefuse() {
        AccountId binay = register("binay@example.com");
        SessionId session = onlySession(binay);
        jdbc.update("UPDATE identity.sessions SET created_at = now() - interval '11 minutes'");

        AccountDeletionFailure failure = failure(deletionService.deleteOwnAccount(binay, session));

        assertThat(failure).isEqualTo(new AccountDeletionFailure.RecentLoginRequired(Duration.ofMinutes(10)));
        assertThat(accountService.findAccount(binay).orElseThrow().deleted()).isFalse();
        assertThat(authenticationService.isSessionActive(session)).isTrue();
    }

    @Test
    void deleteOwnAccountWithAnotherAccountsSessionShouldRefuse() {
        AccountId binay = register("binay@example.com");
        AccountId other = register("binay+other@example.com");

        assertThat(failure(deletionService.deleteOwnAccount(binay, onlySession(other))))
                .isInstanceOf(AccountDeletionFailure.RecentLoginRequired.class);
    }

    @Test
    void deleteAccountWhenListenerRefusesShouldChangeNothing() {
        AccountId binay = register("binay@example.com");
        AccountDeletionBlocker blocker = new AccountDeletionBlocker("ACCOUNT_HAS_OPEN_ORDERS", "Orders on the way");
        when(deletionListener.checkDeletion(binay)).thenReturn(Optional.of(blocker));

        AccountDeletionFailure failure = failure(deletionService.deleteAccount(binay, ADMIN));

        assertThat(failure).isEqualTo(new AccountDeletionFailure.Blocked(blocker));
        AccountDetails account = accountService.findAccount(binay).orElseThrow();
        assertThat(account.deleted()).isFalse();
        assertThat(account.email()).isEqualTo("binay@example.com");
        assertThat(authenticationService.isSessionActive(onlySession(binay))).isTrue();
        verify(deletionListener, never()).accountDeleted(any());
    }

    @Test
    void deleteAccountShouldTakeStaffRolesAndRecordWhoTookThem() {
        AccountId binay = register("binay@example.com");
        success(accountService.grantRole(new ChangeRoleCommand(binay, Role.STORE_OPERATOR, ADMIN)));
        events.clear();

        success(deletionService.deleteAccount(binay, ADMIN));

        verify(roleListener).roleRevoked(binay, Role.STORE_OPERATOR);
        verify(roleListener, never()).roleRevoked(binay, Role.CUSTOMER);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM identity.role_changes
                WHERE account_id = ? AND role = 'STORE_OPERATOR' AND change = 'REVOKED' AND changed_by = ?""",
                Integer.class, binay.value(), ADMIN.value())).isOne();
        AuditRecorded record = events.published(AuditRecorded.class).stream()
                .filter(audit -> audit.action().equals("account.deleted")).findFirst().orElseThrow();
        assertThat(record.actor()).isEqualTo(AuditActor.account(ADMIN.value()));
        assertThat(record.details()).isEqualTo(Map.of("by", "admin"));
    }

    @Test
    void deleteAccountWhenPlatformAdminShouldRefuse() {
        AccountId binay = register("binay@example.com");
        success(accountService.grantRole(new ChangeRoleCommand(binay, Role.PLATFORM_ADMIN, ADMIN)));

        assertThat(failure(deletionService.deleteAccount(binay, ADMIN)))
                .isEqualTo(new AccountDeletionFailure.PlatformAdmin(binay));
        assertThat(accountService.findAccount(binay).orElseThrow().deleted()).isFalse();
    }

    @Test
    void deleteAccountWhenAlreadyDeletedShouldSucceedAndChangeNothing() {
        AccountId binay = register("binay@example.com");
        success(deletionService.deleteAccount(binay, ADMIN));
        events.clear();

        AccountDetails again = success(deletionService.deleteAccount(binay, ADMIN));

        assertThat(again.deleted()).isTrue();
        assertThat(events.published(AccountDeleted.class)).isEmpty();
    }

    @Test
    void deleteAccountWhenUnknownShouldReturnAccountNotFound() {
        AccountId unknown = AccountId.newId();

        assertThat(failure(deletionService.deleteAccount(unknown, ADMIN)))
                .isEqualTo(new AccountDeletionFailure.AccountNotFound(unknown));
    }

    @Test
    void deleteAccountShouldDeleteCodesOfAccountAndItsNumber() {
        AccountId binay = register("binay@example.com");
        jdbc.update("UPDATE identity.accounts SET mobile_number = '+919876543210', mobile_number_verified_at = now() "
                + "WHERE id = ?", binay.value());
        insertCode(null, "LOGIN", "+919876543210");
        insertCode(binay.value(), "ADD_MOBILE_NUMBER", "+919876500000");
        insertCode(null, "LOGIN", "+919811111111");
        jdbc.update("""
                INSERT INTO identity.password_resets (id, account_id, token_hash, created_at, expires_at)
                VALUES (?, ?, ?, now(), now() + interval '30 minutes')""",
                UUID.randomUUID(), binay.value(), "a".repeat(64));

        success(deletionService.deleteAccount(binay, ADMIN));

        assertThat(jdbc.queryForList("SELECT mobile_number FROM identity.otp_codes", String.class))
                .containsExactly("+919811111111");
        assertThat(count("identity.password_resets")).isZero();
    }

    @Test
    void grantRoleWhenAccountDeletedShouldReturnAccountNotFound() {
        AccountId binay = register("binay@example.com");
        success(deletionService.deleteAccount(binay, ADMIN));

        assertThat(failure(accountService.grantRole(new ChangeRoleCommand(binay, Role.RIDER, ADMIN))))
                .isEqualTo(new RoleChangeFailure.AccountNotFound(binay));
    }

    private void insertCode(UUID accountId, String purpose, String number) {
        jdbc.update("""
                INSERT INTO identity.otp_codes (id, account_id, purpose, mobile_number, code_hash, created_at,
                                                expires_at)
                VALUES (?, ?, ?, ?, ?, now(), now() + interval '5 minutes')""",
                UUID.randomUUID(), accountId, purpose, number, "b".repeat(64));
    }

    private AccountId register(String email) {
        Result<TokenPair, ?> registered = authenticationService.register(
                new RegisterAccountCommand(email, "long-enough", "Binay", PHONE));
        assertThat(registered.isSuccess()).isTrue();
        return accountService.findAccountByEmail(email).orElseThrow().id();
    }

    private SessionId onlySession(AccountId accountId) {
        return new SessionId(jdbc.queryForObject("SELECT id FROM identity.sessions WHERE account_id = ?", UUID.class,
                accountId.value()));
    }

    private int count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class);
    }

    private static <S, F> S success(Result<S, F> result) {
        return result.fold(value -> value, failure -> {
            throw new AssertionError("Expected success but got " + failure);
        });
    }

    private static <S, F> F failure(Result<S, F> result) {
        return result.fold(value -> {
            throw new AssertionError("Expected failure but got " + value);
        }, reason -> reason);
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
}
