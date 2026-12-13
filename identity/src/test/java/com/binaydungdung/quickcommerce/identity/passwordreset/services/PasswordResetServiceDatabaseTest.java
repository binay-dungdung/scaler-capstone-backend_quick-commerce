package com.binaydungdung.quickcommerce.identity.passwordreset.services;

import com.binaydungdung.quickcommerce.identity.api.login.AuthenticationFailure;
import com.binaydungdung.quickcommerce.identity.api.login.AuthenticationService;
import com.binaydungdung.quickcommerce.identity.api.login.ClientInfo;
import com.binaydungdung.quickcommerce.identity.api.login.LoginCommand;
import com.binaydungdung.quickcommerce.identity.api.login.RefreshCommand;
import com.binaydungdung.quickcommerce.identity.api.login.TokenPair;
import com.binaydungdung.quickcommerce.identity.api.passwordreset.PasswordResetService;
import com.binaydungdung.quickcommerce.identity.api.passwordreset.RequestPasswordResetCommand;
import com.binaydungdung.quickcommerce.identity.api.passwordreset.ResetPasswordCommand;
import com.binaydungdung.quickcommerce.identity.api.registration.RegisterAccountCommand;
import com.binaydungdung.quickcommerce.notification.api.EmailMessage;
import com.binaydungdung.quickcommerce.notification.email.services.EmailOutboxSender;
import com.binaydungdung.quickcommerce.notification.testing.RecordingEmailSender;
import com.binaydungdung.quickcommerce.shared.domain.events.DomainEventPublisher;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import com.binaydungdung.quickcommerce.shared.testing.MovableClock;
import com.binaydungdung.quickcommerce.shared.testing.TestPostgres;
import com.binaydungdung.quickcommerce.shared.testing.TestRedis;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs password reset against real Postgres, because what matters here is what is committed: only the newest link
 * working, a link working once, every session ending, and a login that checked the old password while the reset ran
 * not getting a session. Scheduling is off in this context, so a test sends the queued emails itself.
 */
@SpringBootTest(properties = {
    "identity.password.bcrypt-strength=10",
    "identity.jwt.issuer=https://auth.binaydungdung.test",
    "identity.jwt.audience=quick-commerce-api",
    "identity.password-reset.link-url=https://app.binaydungdung.test/password-reset"
})
class PasswordResetServiceDatabaseTest {

    private static final ClientInfo PHONE = new ClientInfo("QuickCommerce-Android/3.2", "203.0.113.7");
    private static final String EMAIL = "binay@example.com";

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        TestPostgres.register(registry, "notification", "identity");
        TestRedis.register(registry);
        registry.add("identity.jwt.signing-keys[0].key-id", () -> "test-key");
        registry.add("identity.jwt.signing-keys[0].private-key", PasswordResetServiceDatabaseTest::newPrivateKeyPem);
    }

    @Autowired
    private PasswordResetService service;
    @Autowired
    private AuthenticationService authenticationService;
    @Autowired
    private RecordingEmailSender emails;
    @Autowired
    private EmailOutboxSender emailOutboxSender;
    @Autowired
    private MovableClock clock;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PlatformTransactionManager transactionManager;

    private final ExecutorService otherRequest = Executors.newSingleThreadExecutor();

    @BeforeEach
    void registerAccount() {
        successOf(authenticationService.register(
                new RegisterAccountCommand(EMAIL, "old-password", "Binay", PHONE)));
    }

    @AfterEach
    void cleanUp() {
        otherRequest.shutdownNow();
        jdbc.update("TRUNCATE identity.accounts, notification.email_outbox CASCADE");
        emails.clear();
    }

    @Test
    void resetPasswordShouldReplacePasswordAndEndEverySession() {
        TokenPair phone = successOf(authenticationService.login(new LoginCommand(EMAIL, "old-password", PHONE)));

        successOf(service.resetPassword(new ResetPasswordCommand(requestLink(), "new-password")));

        assertThat(failureOf(authenticationService.login(new LoginCommand(EMAIL, "old-password", PHONE))))
                .isEqualTo(new AuthenticationFailure.InvalidCredentials());
        successOf(authenticationService.login(new LoginCommand(EMAIL, "new-password", PHONE)));
        assertThat(failureOf(authenticationService.refresh(new RefreshCommand(phone.refreshToken()))))
                .isEqualTo(new AuthenticationFailure.InvalidOrExpiredRefreshToken());
        assertThat(count("identity.sessions WHERE revoked_at IS NULL")).isOne();
        assertThat(sentTo(EMAIL)).extracting(EmailMessage::subject)
                .endsWith("Your Quick Commerce password was changed");
    }

    @Test
    void requestPasswordResetWhenAskedAgainShouldReplaceLink() {
        String first = requestLink();
        String second = requestLink();

        assertThat(failureOf(service.resetPassword(new ResetPasswordCommand(first, "new-password"))))
                .isEqualTo(new AuthenticationFailure.InvalidOrExpiredPasswordResetLink());
        successOf(service.resetPassword(new ResetPasswordCommand(second, "new-password")));
        assertThat(count("identity.password_resets")).isOne();
    }

    @Test
    void resetPasswordWhenLinkUsedShouldWorkOnlyOnce() {
        String token = requestLink();
        successOf(service.resetPassword(new ResetPasswordCommand(token, "new-password")));

        assertThat(failureOf(service.resetPassword(new ResetPasswordCommand(token, "another-password"))))
                .isEqualTo(new AuthenticationFailure.InvalidOrExpiredPasswordResetLink());

        successOf(service.resetPassword(new ResetPasswordCommand(requestLink(), "another-password")));
        assertThat(count("identity.password_resets WHERE used_at IS NOT NULL")).isEqualTo(2);
        successOf(authenticationService.login(new LoginCommand(EMAIL, "another-password", PHONE)));
    }

    @Test
    void resetPasswordWhenPasswordIsWeakShouldLeaveLinkWorking() {
        String token = requestLink();

        assertThat(failureOf(service.resetPassword(new ResetPasswordCommand(token, "short"))))
                .isInstanceOf(AuthenticationFailure.WeakPassword.class);
        successOf(service.resetPassword(new ResetPasswordCommand(token, "new-password")));
    }

    @Test
    void resetPasswordWhenLinkExpiredShouldKeepPassword() {
        String token = requestLink();
        clock.moveBy(Duration.ofMinutes(30));

        assertThat(failureOf(service.resetPassword(new ResetPasswordCommand(token, "new-password"))))
                .isEqualTo(new AuthenticationFailure.InvalidOrExpiredPasswordResetLink());
        successOf(authenticationService.login(new LoginCommand(EMAIL, "old-password", PHONE)));
    }

    @Test
    void requestPasswordResetWhenNoAccountShouldStoreNothing() {
        service.requestPasswordReset(new RequestPasswordResetCommand("ghost@example.com"));

        assertThat(sentTo("ghost@example.com")).extracting(EmailMessage::body)
                .singleElement().asString().contains("There is no account with this email");
        assertThat(count("identity.password_resets")).isZero();
    }

    @Test
    void loginWhenOldPasswordCheckedDuringResetShouldStartNoSession() throws Exception {
        String token = requestLink();

        Future<Result<TokenPair, AuthenticationFailure>> login =
                new TransactionTemplate(transactionManager).execute(status -> {
                    successOf(service.resetPassword(new ResetPasswordCommand(token, "new-password")));
                    Future<Result<TokenPair, AuthenticationFailure>> waiting = otherRequest.submit(
                            () -> authenticationService.login(new LoginCommand(EMAIL, "old-password", PHONE)));
                    awaitBlockedQuery();
                    return waiting;
                });

        assertThat(failureOf(login.get(10, TimeUnit.SECONDS)))
                .isEqualTo(new AuthenticationFailure.InvalidCredentials());
        assertThat(count("identity.sessions WHERE revoked_at IS NULL")).isZero();
    }

    @Test
    void resetPasswordWhenSameLinkUsedTwiceAtOnceShouldChangePasswordOnce() throws Exception {
        String token = requestLink();

        Future<Result<Void, AuthenticationFailure>> second =
                new TransactionTemplate(transactionManager).execute(status -> {
                    successOf(service.resetPassword(new ResetPasswordCommand(token, "first-password")));
                    Future<Result<Void, AuthenticationFailure>> waiting = otherRequest.submit(
                            () -> service.resetPassword(new ResetPasswordCommand(token, "second-password")));
                    awaitBlockedQuery();
                    return waiting;
                });

        assertThat(failureOf(second.get(10, TimeUnit.SECONDS)))
                .isEqualTo(new AuthenticationFailure.InvalidOrExpiredPasswordResetLink());
        successOf(authenticationService.login(new LoginCommand(EMAIL, "first-password", PHONE)));
    }

    private String requestLink() {
        service.requestPasswordReset(new RequestPasswordResetCommand(EMAIL));
        emailOutboxSender.sendDue();
        return emails.lastTokenSentTo(EMAIL);
    }

    private List<EmailMessage> sentTo(String email) {
        emailOutboxSender.sendDue();
        return emails.sentTo(email);
    }

    private void awaitBlockedQuery() {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (jdbc.queryForObject("SELECT count(*) FROM pg_locks WHERE NOT granted", Integer.class) == 0) {
            if (System.nanoTime() > deadline) {
                throw new AssertionError("the other request never waited for the reset's lock");
            }
            try {
                Thread.sleep(20);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        }
    }

    private long count(String tableAndCondition) {
        return jdbc.queryForObject("SELECT count(*) FROM " + tableAndCondition, Long.class);
    }

    private static <T> T successOf(Result<T, AuthenticationFailure> result) {
        assertThat(result.isSuccess()).as("expected success but got %s", result).isTrue();
        return result.fold(value -> value, reason -> null);
    }

    private static AuthenticationFailure failureOf(Result<?, AuthenticationFailure> result) {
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

    @TestConfiguration
    static class TestBeans {

        @Bean
        MovableClock clock() {
            return new MovableClock(Instant.now());
        }

        @Bean
        DomainEventPublisher events() {
            return event -> {
            };
        }

        @Bean
        @Primary
        RecordingEmailSender recordingEmailSender() {
            return new RecordingEmailSender();
        }
    }
}