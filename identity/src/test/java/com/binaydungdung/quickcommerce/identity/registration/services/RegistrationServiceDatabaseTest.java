package com.binaydungdung.quickcommerce.identity.registration.services;

import com.binaydungdung.quickcommerce.identity.api.login.AuthenticationFailure;
import com.binaydungdung.quickcommerce.identity.api.login.AuthenticationService;
import com.binaydungdung.quickcommerce.identity.api.login.ClientInfo;
import com.binaydungdung.quickcommerce.identity.api.login.LoginCommand;
import com.binaydungdung.quickcommerce.identity.api.login.TokenPair;
import com.binaydungdung.quickcommerce.identity.api.registration.ConfirmRegistrationCommand;
import com.binaydungdung.quickcommerce.identity.api.registration.RegisterAccountCommand;
import com.binaydungdung.quickcommerce.identity.api.registration.RegistrationService;
import com.binaydungdung.quickcommerce.identity.api.registration.StartRegistrationCommand;
import com.binaydungdung.quickcommerce.notification.api.EmailMessage;
import com.binaydungdung.quickcommerce.notification.api.EmailOutbox;
import com.binaydungdung.quickcommerce.notification.email.services.EmailOutboxSender;
import com.binaydungdung.quickcommerce.notification.testing.RecordingEmailSender;
import com.binaydungdung.quickcommerce.shared.domain.events.DomainEventPublisher;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import com.binaydungdung.quickcommerce.shared.testing.MovableClock;
import com.binaydungdung.quickcommerce.shared.testing.TestPostgres;
import com.binaydungdung.quickcommerce.shared.testing.TestRedis;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.IllegalTransactionStateException;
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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Runs registration against real Postgres, because what matters here is what is committed: no account until the link
 * is opened, only the newest link working, an email queued only with a commit, and two requests with one link creating
 * one account. Scheduling is off in this context, so a test sends the queued emails itself before it reads them.
 */
@SpringBootTest(properties = {
    "identity.password.bcrypt-strength=10",
    "identity.jwt.issuer=https://auth.binaydungdung.test",
    "identity.jwt.audience=quick-commerce-api",
    "identity.registration.link-url=https://app.binaydungdung.test/register/confirm"
})
class RegistrationServiceDatabaseTest {

    private static final ClientInfo PHONE = new ClientInfo("QuickCommerce-Android/3.2", "203.0.113.7");
    private static final String EMAIL = "binay@example.com";

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        TestPostgres.register(registry, "notification", "identity");
        TestRedis.register(registry);
        registry.add("identity.jwt.signing-keys[0].key-id", () -> "test-key");
        registry.add("identity.jwt.signing-keys[0].private-key", RegistrationServiceDatabaseTest::newPrivateKeyPem);
    }

    @Autowired
    private RegistrationService service;
    @Autowired
    private AuthenticationService authenticationService;
    @Autowired
    private RecordingEmailSender emails;
    @Autowired
    private EmailOutboxSender emailOutboxSender;
    @Autowired
    private EmailOutbox emailOutbox;
    @Autowired
    private MovableClock clock;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PlatformTransactionManager transactionManager;

    private final ExecutorService secondRequest = Executors.newSingleThreadExecutor();

    @AfterEach
    void cleanUp() {
        secondRequest.shutdownNow();
        jdbc.update("TRUNCATE identity.accounts, identity.pending_registrations, notification.email_outbox CASCADE");
        emails.clear();
    }

    @Test
    void confirmRegistrationShouldAllowLoginOnlyAfterLinkIsOpened() {
        register("Binay@Example.com", "long-enough");

        assertThat(count("identity.accounts")).isZero();
        assertThat(failureOf(authenticationService.login(new LoginCommand(EMAIL, "long-enough", PHONE))))
                .isEqualTo(new AuthenticationFailure.InvalidCredentials());

        successOf(service.confirmRegistration(new ConfirmRegistrationCommand(lastTokenSentTo(EMAIL), PHONE)));

        assertThat(jdbc.queryForObject("SELECT email FROM identity.accounts", String.class)).isEqualTo(EMAIL);
        assertThat(count("identity.sessions")).isOne();
        assertThat(count("identity.pending_registrations WHERE confirmed_at IS NOT NULL")).isOne();
        successOf(authenticationService.login(new LoginCommand(EMAIL, "long-enough", PHONE)));
    }

    @Test
    void startRegistrationWhenAskedAgainShouldReplacePasswordAndLink() {
        register(EMAIL, "first-password");
        String first = lastTokenSentTo(EMAIL);
        register(EMAIL, "second-password");
        String second = lastTokenSentTo(EMAIL);

        assertThat(failureOf(service.confirmRegistration(new ConfirmRegistrationCommand(first, PHONE))))
                .isEqualTo(new AuthenticationFailure.InvalidOrExpiredRegistrationLink());
        successOf(service.confirmRegistration(new ConfirmRegistrationCommand(second, PHONE)));

        assertThat(failureOf(authenticationService.login(new LoginCommand(EMAIL, "first-password", PHONE))))
                .isEqualTo(new AuthenticationFailure.InvalidCredentials());
        successOf(authenticationService.login(new LoginCommand(EMAIL, "second-password", PHONE)));
    }

    @Test
    void startRegistrationWhenEmailIsRegisteredShouldSendNoteAndStoreNothing() {
        register(EMAIL, "long-enough");
        successOf(service.confirmRegistration(new ConfirmRegistrationCommand(lastTokenSentTo(EMAIL), PHONE)));

        register(EMAIL, "another-password");

        assertThat(sentTo(EMAIL)).extracting(EmailMessage::subject).containsExactly(
                "Confirm your email for Quick Commerce", "You already have a Quick Commerce account");
        assertThat(count("identity.pending_registrations")).isOne();
        successOf(authenticationService.login(new LoginCommand(EMAIL, "long-enough", PHONE)));
    }

    @Test
    void confirmRegistrationWhenLinkUsedShouldWorkOnlyOnce() {
        register(EMAIL, "long-enough");
        ConfirmRegistrationCommand confirm = new ConfirmRegistrationCommand(lastTokenSentTo(EMAIL), PHONE);
        successOf(service.confirmRegistration(confirm));

        assertThat(failureOf(service.confirmRegistration(confirm)))
                .isEqualTo(new AuthenticationFailure.InvalidOrExpiredRegistrationLink());
        assertThat(count("identity.accounts")).isOne();
    }

    @Test
    void confirmRegistrationWhenLinkExpiredShouldRefuseUntilRegisteringAgain() {
        register(EMAIL, "long-enough");
        String expired = lastTokenSentTo(EMAIL);
        clock.moveBy(Duration.ofHours(24));

        assertThat(failureOf(service.confirmRegistration(new ConfirmRegistrationCommand(expired, PHONE))))
                .isEqualTo(new AuthenticationFailure.InvalidOrExpiredRegistrationLink());
        assertThat(count("identity.accounts")).isZero();

        register(EMAIL, "long-enough");
        successOf(service.confirmRegistration(new ConfirmRegistrationCommand(lastTokenSentTo(EMAIL), PHONE)));
    }

    @Test
    void confirmRegistrationWhenEmailGotAccountMeanwhileShouldConflictAndRollBack() {
        register(EMAIL, "long-enough");
        String token = lastTokenSentTo(EMAIL);
        successOf(authenticationService.register(new RegisterAccountCommand(EMAIL, "other-password", "Binay", PHONE)));

        assertThat(failureOf(service.confirmRegistration(new ConfirmRegistrationCommand(token, PHONE))))
                .isEqualTo(new AuthenticationFailure.EmailAlreadyRegistered(EMAIL));
        assertThat(count("identity.pending_registrations WHERE confirmed_at IS NULL")).isOne();
        assertThat(count("identity.accounts")).isOne();
    }

    @Test
    void startRegistrationWhenRolledBackShouldQueueNoEmail() {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            register(EMAIL, "long-enough");
            status.setRollbackOnly();
        });

        assertThat(count("notification.email_outbox")).isZero();
        assertThat(count("identity.pending_registrations")).isZero();
        assertThat(sentTo(EMAIL)).isEmpty();
    }

    @Test
    void startRegistrationShouldKeepEmailInOutboxUntilSent() {
        register(EMAIL, "long-enough");

        assertThat(emails.sentTo(EMAIL)).isEmpty();
        assertThat(count("notification.email_outbox WHERE recipient = '" + EMAIL + "'")).isOne();

        assertThat(emailOutboxSender.sendDue()).isOne();
        assertThat(emails.sentTo(EMAIL)).hasSize(1);
        assertThat(count("notification.email_outbox")).isZero();
    }

    @Test
    void addWhenNoTransactionShouldThrowException() {
        assertThatThrownBy(() -> emailOutbox.add(new EmailMessage(EMAIL, "Subject", "Body")))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    @Test
    void confirmRegistrationWhenSameLinkUsedTwiceAtOnceShouldCreateOneAccount() throws Exception {
        register(EMAIL, "long-enough");
        ConfirmRegistrationCommand confirm = new ConfirmRegistrationCommand(lastTokenSentTo(EMAIL), PHONE);

        Future<Result<TokenPair, AuthenticationFailure>> second =
                new TransactionTemplate(transactionManager).execute(status -> {
                    successOf(service.confirmRegistration(confirm));
                    Future<Result<TokenPair, AuthenticationFailure>> waiting =
                            secondRequest.submit(() -> service.confirmRegistration(confirm));
                    awaitBlockedQuery();
                    return waiting;
                });

        assertThat(failureOf(second.get(10, TimeUnit.SECONDS)))
                .isEqualTo(new AuthenticationFailure.InvalidOrExpiredRegistrationLink());
        assertThat(count("identity.accounts")).isOne();
        assertThat(count("identity.sessions")).isOne();
    }

    private void register(String email, String password) {
        Result<Void, AuthenticationFailure> result =
                service.startRegistration(new StartRegistrationCommand(email, password, "Binay"));
        assertThat(result.isSuccess()).as("register %s", result).isTrue();
    }

    private String lastTokenSentTo(String email) {
        emailOutboxSender.sendDue();
        return emails.lastTokenSentTo(email);
    }

    private List<EmailMessage> sentTo(String email) {
        emailOutboxSender.sendDue();
        return emails.sentTo(email);
    }

    private void awaitBlockedQuery() {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (jdbc.queryForObject("SELECT count(*) FROM pg_locks WHERE NOT granted", Integer.class) == 0) {
            if (System.nanoTime() > deadline) {
                throw new AssertionError("the second request never waited for the first one's lock");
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
        T value = result.fold(success -> success, reason -> null);
        assertThat(value).as("expected success but got %s", result).isNotNull();
        return value;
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