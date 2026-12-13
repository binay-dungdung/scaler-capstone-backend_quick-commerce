package com.binaydungdung.quickcommerce.identity.account.services;

import com.binaydungdung.quickcommerce.identity.api.account.AccountDetails;
import com.binaydungdung.quickcommerce.identity.api.account.AccountEmailService;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.identity.api.account.AccountService;
import com.binaydungdung.quickcommerce.identity.api.account.ChangeRoleCommand;
import com.binaydungdung.quickcommerce.identity.api.account.Role;
import com.binaydungdung.quickcommerce.identity.api.account.RoleChangeDetails;
import com.binaydungdung.quickcommerce.identity.api.account.RoleChangeFailure;
import com.binaydungdung.quickcommerce.identity.api.account.RoleChangeKind;
import com.binaydungdung.quickcommerce.identity.api.account.RoleListener;
import com.binaydungdung.quickcommerce.identity.api.login.AuthenticationService;
import com.binaydungdung.quickcommerce.identity.api.login.ClientInfo;
import com.binaydungdung.quickcommerce.identity.api.login.TokenPair;
import com.binaydungdung.quickcommerce.identity.api.registration.RegisterAccountCommand;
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
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * Roles on a real database, with real sessions, so a role taken away can be seen to end them. The context is closed
 * after the class, so its connections do not count against the test database's limit while later classes run.
 */
@DirtiesContext
@SpringBootTest(properties = {
        "identity.password.bcrypt-strength=10",
        "identity.jwt.issuer=https://auth.binaydungdung.test",
        "identity.jwt.audience=quick-commerce-api"
})
class AccountServiceDatabaseTest {

    private static final ClientInfo PHONE = new ClientInfo("QuickCommerce-Android/3.2", "203.0.113.7");
    private static final AccountId ADMIN = new AccountId(UUID.fromString("4c2f8d61-0b6e-4a8e-9a57-2f0d3c8b1e01"));

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        TestPostgres.register(registry, "notification", "identity");
        TestRedis.register(registry);
        registry.add("identity.jwt.signing-keys[0].key-id", () -> "test-key");
        registry.add("identity.jwt.signing-keys[0].private-key", AccountServiceDatabaseTest::newPrivateKeyPem);
    }

    @Autowired
    private AccountService accountService;
    @Autowired
    private AuthenticationService authenticationService;
    @Autowired
    private AccountEmailService accountEmailService;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @Autowired
    private StringRedisTemplate redis;
    @MockitoBean
    private RoleListener roleListener;

    private final ExecutorService firstRequest = Executors.newSingleThreadExecutor();
    private final ExecutorService secondRequest = Executors.newSingleThreadExecutor();

    @AfterEach
    void cleanUp() {
        firstRequest.shutdownNow();
        secondRequest.shutdownNow();
        jdbc.update("TRUNCATE identity.accounts CASCADE");
        jdbc.update("DELETE FROM notification.email_outbox");
        redis.delete(redis.keys("identity:session-status:*"));
    }

    @Test
    void grantRoleShouldGiveRoleOnceAndRecordWhoGaveIt() {
        AccountId binay = register("binay@example.com");

        AccountDetails changed = success(accountService.grantRole(grant(binay, Role.STORE_OPERATOR)));
        success(accountService.grantRole(grant(binay, Role.STORE_OPERATOR)));

        assertThat(changed.roles()).containsExactlyInAnyOrder(Role.CUSTOMER, Role.STORE_OPERATOR);
        assertThat(accountService.findAccount(binay).orElseThrow().roles())
                .containsExactlyInAnyOrder(Role.CUSTOMER, Role.STORE_OPERATOR);
        List<RoleChangeDetails> history = accountService.listRoleChanges(binay, 10);
        assertThat(history).hasSize(1);
        assertThat(history.get(0).role()).isEqualTo(Role.STORE_OPERATOR);
        assertThat(history.get(0).change()).isEqualTo(RoleChangeKind.GRANTED);
        assertThat(history.get(0).changedBy()).isEqualTo(ADMIN);
    }

    @Test
    void revokeRoleShouldEndEverySessionAndTellListeners() {
        AccountId binay = register("binay@example.com");
        success(accountService.grantRole(grant(binay, Role.STORE_OPERATOR)));
        assertThat(activeSessions(binay)).isEqualTo(1);

        AccountDetails changed = success(accountService.revokeRole(grant(binay, Role.STORE_OPERATOR)));
        success(accountService.revokeRole(grant(binay, Role.STORE_OPERATOR)));

        assertThat(changed.roles()).containsExactly(Role.CUSTOMER);
        assertThat(activeSessions(binay)).isZero();
        verify(roleListener, times(1)).roleRevoked(binay, Role.STORE_OPERATOR);
        assertThat(accountService.listRoleChanges(binay, 10)).extracting(RoleChangeDetails::change)
                .containsExactly(RoleChangeKind.REVOKED, RoleChangeKind.GRANTED);
    }

    @Test
    void revokeRoleWhenAccountLacksRoleShouldEndNothing() {
        AccountId binay = register("binay@example.com");

        success(accountService.revokeRole(grant(binay, Role.RIDER)));

        assertThat(activeSessions(binay)).isEqualTo(1);
        assertThat(accountService.listRoleChanges(binay, 10)).isEmpty();
        verify(roleListener, never()).roleRevoked(any(), any());
    }

    @Test
    void revokeRoleWhenOwnAdminRoleShouldRefuseButAllowAnotherAdmins() {
        AccountId binay = register("binay@example.com");
        success(accountService.grantRole(new ChangeRoleCommand(binay, Role.PLATFORM_ADMIN, ADMIN)));

        assertThat(accountService.revokeRole(new ChangeRoleCommand(binay, Role.PLATFORM_ADMIN, binay)))
                .isEqualTo(Result.failure(new RoleChangeFailure.CannotRevokeOwnAdminRole(binay)));
        assertThat(accountService.findAccount(binay).orElseThrow().hasRole(Role.PLATFORM_ADMIN)).isTrue();

        success(accountService.revokeRole(new ChangeRoleCommand(binay, Role.PLATFORM_ADMIN, ADMIN)));
        assertThat(accountService.findAccount(binay).orElseThrow().hasRole(Role.PLATFORM_ADMIN)).isFalse();
    }

    @Test
    void grantRoleWhenAccountIsUnknownShouldReturnNotFound() {
        AccountId nobody = AccountId.newId();

        assertThat(accountService.grantRole(grant(nobody, Role.RIDER)))
                .isEqualTo(Result.failure(new RoleChangeFailure.AccountNotFound(nobody)));
        assertThat(accountService.revokeRole(grant(nobody, Role.RIDER)))
                .isEqualTo(Result.failure(new RoleChangeFailure.AccountNotFound(nobody)));
        assertThat(accountService.findAccount(nobody)).isEmpty();
        assertThat(accountService.findAccountByEmail("nobody@example.com")).isEmpty();
        assertThat(accountService.findAccountByEmail(" ")).isEmpty();
    }

    @Test
    void findAccountByEmailShouldIgnoreHowEmailIsWritten() {
        AccountId binay = register("binay@example.com");

        AccountDetails found = accountService.findAccountByEmail("  Binay@Example.COM ").orElseThrow();

        assertThat(found.id()).isEqualTo(binay);
        assertThat(found.displayName()).isEqualTo("Binay");
        assertThat(found.locked()).isFalse();
    }

    @Test
    void holdsRoleWhenNoTransactionShouldThrowException() {
        AccountId binay = register("binay@example.com");

        assertThatThrownBy(() -> accountService.holdsRole(binay, Role.CUSTOMER))
                .isInstanceOf(IllegalTransactionStateException.class);
        assertThat(holdsRoleInTransaction(binay, Role.CUSTOMER)).isTrue();
        assertThat(holdsRoleInTransaction(binay, Role.RIDER)).isFalse();
        assertThat(holdsRoleInTransaction(AccountId.newId(), Role.CUSTOMER)).isFalse();
    }

    @Test
    void revokeRoleWhenAnotherTransactionHoldsRoleShouldWait() throws Exception {
        AccountId binay = register("binay@example.com");
        success(accountService.grantRole(grant(binay, Role.STORE_OPERATOR)));
        CountDownLatch checked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);

        Future<Boolean> relying = firstRequest.submit(() -> transaction.execute(status -> {
            boolean holds = accountService.holdsRole(binay, Role.STORE_OPERATOR);
            checked.countDown();
            await(release);
            return holds;
        }));
        assertThat(checked.await(5, TimeUnit.SECONDS)).isTrue();
        Future<?> revoke = secondRequest.submit(() -> accountService.revokeRole(grant(binay, Role.STORE_OPERATOR)));

        Thread.sleep(300);
        assertThat(revoke.isDone()).isFalse();
        release.countDown();
        assertThat(relying.get(5, TimeUnit.SECONDS)).isTrue();
        revoke.get(5, TimeUnit.SECONDS);
        assertThat(accountService.findAccount(binay).orElseThrow().hasRole(Role.STORE_OPERATOR)).isFalse();
    }

    @Test
    void emailAccountShouldQueueEmailOnlyWhenCallersTransactionCommits() {
        AccountId binay = register("binay@example.com");
        TransactionTemplate transactions = new TransactionTemplate(transactionManager);

        Boolean queued = transactions.execute(status ->
                accountEmailService.emailAccount(binay, "Your order 9D8C7B6A is confirmed", "It is packed.\n"));
        transactions.executeWithoutResult(status -> {
            accountEmailService.emailAccount(binay, "Rolled back", "Never sent.\n");
            status.setRollbackOnly();
        });

        assertThat(queued).isTrue();
        assertThat(jdbc.queryForList("SELECT recipient, subject, body FROM notification.email_outbox"))
                .singleElement().satisfies(row -> {
                    assertThat(row.get("recipient")).isEqualTo("binay@example.com");
                    assertThat(row.get("subject")).isEqualTo("Your order 9D8C7B6A is confirmed");
                    assertThat(row.get("body")).isEqualTo("Hi Binay,\n\nIt is packed.\n");
                });
        Boolean unknown = transactions.execute(status -> accountEmailService.emailAccount(
                new AccountId(UUID.randomUUID()), "Nobody", "Nobody.\n"));
        assertThat(unknown).isFalse();
        assertThatThrownBy(() -> accountEmailService.emailAccount(binay, "Outside", "No transaction.\n"))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    private AccountId register(String email) {
        Result<TokenPair, ?> registered = authenticationService.register(
                new RegisterAccountCommand(email, "long-enough", "Binay", PHONE));
        assertThat(registered.isSuccess()).isTrue();
        return accountService.findAccountByEmail(email).orElseThrow().id();
    }

    private boolean holdsRoleInTransaction(AccountId accountId, Role role) {
        Boolean holds = new TransactionTemplate(transactionManager)
                .execute(status -> accountService.holdsRole(accountId, role));
        return Boolean.TRUE.equals(holds);
    }

    private int activeSessions(AccountId accountId) {
        Integer count = jdbc.queryForObject(
                "SELECT count(*) FROM identity.sessions WHERE account_id = ? AND revoked_at IS NULL",
                Integer.class, accountId.value());
        return count == null ? 0 : count;
    }

    private static ChangeRoleCommand grant(AccountId accountId, Role role) {
        return new ChangeRoleCommand(accountId, role, ADMIN);
    }

    private static <S, F> S success(Result<S, F> result) {
        return result.fold(value -> value, failure -> {
            throw new AssertionError("Expected success but got " + failure);
        });
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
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
        DomainEventPublisher events() {
            return event -> {
            };
        }
    }
}
