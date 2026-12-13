package com.binaydungdung.quickcommerce.identity.otp.services;

import com.binaydungdung.quickcommerce.identity.api.account.AccountEmailService;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.identity.api.login.AuthenticationFailure;
import com.binaydungdung.quickcommerce.identity.api.login.AuthenticationService;
import com.binaydungdung.quickcommerce.identity.api.login.ClientInfo;
import com.binaydungdung.quickcommerce.identity.api.otp.CodeSent;
import com.binaydungdung.quickcommerce.identity.api.otp.OtpLogin;
import com.binaydungdung.quickcommerce.identity.api.otp.OtpLoginCommand;
import com.binaydungdung.quickcommerce.identity.api.otp.OtpLoginService;
import com.binaydungdung.quickcommerce.identity.api.registration.RegisterAccountCommand;
import com.binaydungdung.quickcommerce.notification.testing.RecordingEmailSender;
import com.binaydungdung.quickcommerce.notification.testing.RecordingSmsSender;
import com.binaydungdung.quickcommerce.shared.domain.events.DomainEventPublisher;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import com.binaydungdung.quickcommerce.shared.domain.phone.MobileNumber;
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
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs OTP login and sign up against real Postgres, because what matters is what is committed: a code working once,
 * wrong tries being counted even though the login fails, the limits on asking again holding without Redis, and two
 * logins or sign ups with one code getting one session or one account. SMS are kept by {@link RecordingSmsSender} once the transaction commits.
 */
@SpringBootTest(properties = {
    "identity.password.bcrypt-strength=10",
    "identity.jwt.issuer=https://auth.binaydungdung.test",
    "identity.jwt.audience=quick-commerce-api"
})
class OtpLoginServiceDatabaseTest {

    private static final ClientInfo PHONE = new ClientInfo("QuickCommerce-Android/3.2", "203.0.113.7");
    private static final String EMAIL = "binay@example.com";
    private static final MobileNumber NUMBER = new MobileNumber("+919876543210");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        TestPostgres.register(registry, "notification", "identity");
        TestRedis.register(registry);
        registry.add("identity.jwt.signing-keys[0].key-id", () -> "test-key");
        registry.add("identity.jwt.signing-keys[0].private-key", OtpLoginServiceDatabaseTest::newPrivateKeyPem);
    }

    @Autowired
    private OtpLoginService service;
    @Autowired
    private AuthenticationService authenticationService;
    @Autowired
    private OtpCodeCleanup cleanup;
    @Autowired
    private AccountEmailService accountEmails;
    @Autowired
    private RecordingSmsSender sms;
    @Autowired
    private MovableClock clock;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PlatformTransactionManager transactionManager;

    private final ExecutorService otherRequest = Executors.newSingleThreadExecutor();
    private UUID accountId;

    @BeforeEach
    void registerAccountWithNumber() {
        successOf(authenticationService.register(new RegisterAccountCommand(EMAIL, "long-enough", "Binay", PHONE)));
        accountId = jdbc.queryForObject("SELECT id FROM identity.accounts WHERE email = ?", UUID.class, EMAIL);
        jdbc.update("UPDATE identity.accounts SET mobile_number = ?, mobile_number_verified_at = now() WHERE id = ?",
                NUMBER.value(), accountId);
    }

    @AfterEach
    void cleanUp() {
        otherRequest.shutdownNow();
        jdbc.update("TRUNCATE identity.accounts, notification.email_outbox CASCADE");
        sms.clear();
    }

    @Test
    void loginWithCodeShouldLogInOnceAndStartSession() {
        CodeSent sent = successOf(service.sendLoginCode(NUMBER));
        String code = sms.firstCode(NUMBER);

        OtpLogin login = successOf(service.loginWithCode(new OtpLoginCommand(NUMBER, code, null, PHONE)));

        assertThat(sent).isEqualTo(new CodeSent(Duration.ofMinutes(5), Duration.ofSeconds(30)));
        assertThat(login.signedUp()).isFalse();
        assertThat(login.tokens().accessToken()).isNotBlank();
        assertThat(sms.sentTo(NUMBER).get(0).body()).contains("expires in 5 minutes").contains("Never share it");
        assertThat(count("identity.sessions WHERE revoked_at IS NULL AND account_id = '" + accountId + "'"))
                .isEqualTo(2);
        assertThat(failureOf(service.loginWithCode(new OtpLoginCommand(NUMBER, code, null, PHONE))))
                .isEqualTo(new AuthenticationFailure.InvalidOrExpiredCode());
        assertThat(jdbc.queryForObject("SELECT end_reason FROM identity.otp_codes", String.class)).isEqualTo("USED");
    }

    @Test
    void loginWithCodeWhenNumberHasNoAccountShouldSignUpOnceNameIsGiven() {
        MobileNumber newNumber = new MobileNumber("+919999900000");
        successOf(service.sendLoginCode(newNumber));
        String code = sms.firstCode(newNumber);

        assertThat(failureOf(service.loginWithCode(new OtpLoginCommand(newNumber, code, null, PHONE))))
                .isEqualTo(new AuthenticationFailure.DisplayNameRequired());
        assertThat(failureOf(service.loginWithCode(new OtpLoginCommand(newNumber, code, " ", PHONE))))
                .isEqualTo(new AuthenticationFailure.DisplayNameRequired());
        assertThat(count("identity.otp_codes WHERE ended_at IS NULL AND wrong_tries = 0")).isOne();

        OtpLogin login = successOf(service.loginWithCode(new OtpLoginCommand(newNumber, code, "Binay", PHONE)));

        assertThat(login.signedUp()).isTrue();
        assertThat(jdbc.queryForMap("""
                SELECT email, password_hash, display_name, status, mobile_number_verified_at IS NOT NULL AS verified
                FROM identity.accounts WHERE mobile_number = ?""", newNumber.value()))
                .containsEntry("email", null).containsEntry("password_hash", null)
                .containsEntry("display_name", "Binay").containsEntry("status", "ACTIVE").containsEntry("verified", true);
        UUID newAccount = jdbc.queryForObject("SELECT id FROM identity.accounts WHERE mobile_number = ?", UUID.class,
                newNumber.value());
        assertThat(jdbc.queryForList("SELECT role FROM identity.account_roles WHERE account_id = ?", String.class,
                newAccount)).containsExactly("CUSTOMER");
        assertThat(count("identity.sessions WHERE revoked_at IS NULL AND account_id = '" + newAccount + "'")).isOne();
        assertThat(failureOf(service.loginWithCode(new OtpLoginCommand(newNumber, code, "Binay", PHONE))))
                .isEqualTo(new AuthenticationFailure.InvalidOrExpiredCode());
    }

    @Test
    void loginWithCodeWhenNumberSignedUpShouldLogInToSameAccount() {
        MobileNumber newNumber = new MobileNumber("+919999900000");
        successOf(service.sendLoginCode(newNumber));
        successOf(service.loginWithCode(new OtpLoginCommand(newNumber, sms.firstCode(newNumber), "Binay", PHONE)));
        clock.moveBy(Duration.ofMinutes(1));

        successOf(service.sendLoginCode(newNumber));
        OtpLogin again = successOf(service.loginWithCode(
                new OtpLoginCommand(newNumber, sms.codeNumber(2, newNumber), "Someone Else", PHONE)));

        assertThat(again.signedUp()).isFalse();
        assertThat(jdbc.queryForList("SELECT display_name FROM identity.accounts WHERE mobile_number = ?",
                String.class, newNumber.value())).containsExactly("Binay");
    }

    @Test
    void sendLoginCodeShouldAnswerSameWhetherOrNotNumberHasAccount() {
        assertThat(service.sendLoginCode(NUMBER)).isEqualTo(service.sendLoginCode(new MobileNumber("+919999900001")));
    }

    @Test
    void sendLoginCodeWhenCountryNotAllowedShouldSendNothing() {
        MobileNumber foreign = new MobileNumber("+14155550123");

        assertThat(failureOf(service.sendLoginCode(foreign)))
                .isEqualTo(new AuthenticationFailure.CountryNotSupported(List.of("+91")));
        assertThat(sms.countAfterAWhile(foreign)).isZero();
        assertThat(count("identity.otp_codes")).isZero();
    }

    @Test
    void loginWithCodeWhenCodeIsWrongForNewNumberShouldCountTryAndSignUpNothing() {
        MobileNumber newNumber = new MobileNumber("+919999900000");
        successOf(service.sendLoginCode(newNumber));
        String code = sms.firstCode(newNumber);
        String wrong = code.equals("000000") ? "111111" : "000000";

        assertThat(failureOf(service.loginWithCode(new OtpLoginCommand(newNumber, wrong, "Binay", PHONE))))
                .isEqualTo(new AuthenticationFailure.InvalidOrExpiredCode());
        assertThat(jdbc.queryForObject("SELECT wrong_tries FROM identity.otp_codes", Integer.class)).isOne();
        assertThat(count("identity.accounts WHERE mobile_number = '" + newNumber.value() + "'")).isZero();
    }

    @Test
    void emailAccountWhenAccountHasNoEmailShouldSkipEmail() {
        MobileNumber newNumber = new MobileNumber("+919999900000");
        successOf(service.sendLoginCode(newNumber));
        successOf(service.loginWithCode(new OtpLoginCommand(newNumber, sms.firstCode(newNumber), "Binay", PHONE)));
        UUID newAccount = jdbc.queryForObject("SELECT id FROM identity.accounts WHERE mobile_number = ?", UUID.class,
                newNumber.value());
        long emailsBefore = count("notification.email_outbox");

        Boolean emailed = new TransactionTemplate(transactionManager).execute(status ->
                accountEmails.emailAccount(new AccountId(newAccount), "Your order is confirmed", "On its way soon."));

        assertThat(emailed).isFalse();
        assertThat(count("notification.email_outbox")).isEqualTo(emailsBefore);
    }

    @Test
    void loginWithCodeWhenTwoSignUpsUseSameCodeShouldMakeOneAccount() throws Exception {
        MobileNumber newNumber = new MobileNumber("+919999900000");
        successOf(service.sendLoginCode(newNumber));
        String code = sms.firstCode(newNumber);

        Future<Result<OtpLogin, AuthenticationFailure>> second =
                new TransactionTemplate(transactionManager).execute(status -> {
                    successOf(service.loginWithCode(new OtpLoginCommand(newNumber, code, "Binay", PHONE)));
                    Future<Result<OtpLogin, AuthenticationFailure>> waiting = otherRequest.submit(
                            () -> service.loginWithCode(new OtpLoginCommand(newNumber, code, "Binay", PHONE)));
                    awaitBlockedQuery();
                    return waiting;
                });

        assertThat(failureOf(second.get(10, TimeUnit.SECONDS)))
                .isEqualTo(new AuthenticationFailure.InvalidOrExpiredCode());
        assertThat(count("identity.accounts WHERE mobile_number = '" + newNumber.value() + "'")).isOne();
    }

    @Test
    void loginWithCodeWhenFifthTryIsWrongShouldEndCode() {
        service.sendLoginCode(NUMBER);
        String code = sms.firstCode(NUMBER);
        String wrong = code.equals("000000") ? "111111" : "000000";

        for (int i = 0; i < 4; i++) {
            failureOf(service.loginWithCode(new OtpLoginCommand(NUMBER, wrong, null, PHONE)));
        }
        assertThat(jdbc.queryForObject("SELECT wrong_tries FROM identity.otp_codes", Integer.class)).isEqualTo(4);
        failureOf(service.loginWithCode(new OtpLoginCommand(NUMBER, wrong, null, PHONE)));

        assertThat(failureOf(service.loginWithCode(new OtpLoginCommand(NUMBER, code, null, PHONE))))
                .isEqualTo(new AuthenticationFailure.InvalidOrExpiredCode());
        assertThat(jdbc.queryForObject("SELECT end_reason FROM identity.otp_codes", String.class))
                .isEqualTo("TOO_MANY_TRIES");
    }

    @Test
    void sendLoginCodeWhenAskedAgainAfterWaitShouldReplaceCode() {
        service.sendLoginCode(NUMBER);
        String first = sms.firstCode(NUMBER);
        clock.moveBy(Duration.ofSeconds(30));
        service.sendLoginCode(NUMBER);
        String second = sms.codeNumber(2, NUMBER);

        if (!first.equals(second)) {
            assertThat(failureOf(service.loginWithCode(new OtpLoginCommand(NUMBER, first, null, PHONE))))
                    .isEqualTo(new AuthenticationFailure.InvalidOrExpiredCode());
        }
        successOf(service.loginWithCode(new OtpLoginCommand(NUMBER, second, null, PHONE)));
        assertThat(count("identity.otp_codes WHERE end_reason = 'REPLACED'")).isOne();
    }

    @Test
    void sendLoginCodeWhenAskedAgainTooSoonShouldSendNothing() {
        service.sendLoginCode(NUMBER);
        String first = sms.firstCode(NUMBER);
        clock.moveBy(Duration.ofSeconds(29));

        service.sendLoginCode(NUMBER);

        assertThat(sms.countAfterAWhile(NUMBER)).isOne();
        successOf(service.loginWithCode(new OtpLoginCommand(NUMBER, first, null, PHONE)));
    }

    @Test
    void sendLoginCodeShouldSendAtMostFiveCodesAnHour() {
        for (int i = 0; i < 6; i++) {
            service.sendLoginCode(NUMBER);
            clock.moveBy(Duration.ofMinutes(1));
        }
        assertThat(sms.countAfterAWhile(NUMBER)).isEqualTo(5);

        clock.moveBy(Duration.ofMinutes(55));
        service.sendLoginCode(NUMBER);
        sms.codeNumber(6, NUMBER);
    }

    @Test
    void loginWithCodeWhenCodeExpiredShouldRefuseWithoutCountingTry() {
        service.sendLoginCode(NUMBER);
        String code = sms.firstCode(NUMBER);
        clock.moveBy(Duration.ofMinutes(5));

        assertThat(failureOf(service.loginWithCode(new OtpLoginCommand(NUMBER, code, null, PHONE))))
                .isEqualTo(new AuthenticationFailure.InvalidOrExpiredCode());
        assertThat(jdbc.queryForObject("SELECT wrong_tries FROM identity.otp_codes", Integer.class)).isZero();
    }

    @Test
    void loginWithCodeWhenAccountIsLockedShouldSayLockedOnlyWithRightCode() {
        jdbc.update("UPDATE identity.accounts SET status = 'LOCKED' WHERE id = ?", accountId);
        service.sendLoginCode(NUMBER);
        String code = sms.firstCode(NUMBER);
        String wrong = code.equals("000000") ? "111111" : "000000";

        assertThat(failureOf(service.loginWithCode(new OtpLoginCommand(NUMBER, wrong, null, PHONE))))
                .isEqualTo(new AuthenticationFailure.InvalidOrExpiredCode());
        assertThat(failureOf(service.loginWithCode(new OtpLoginCommand(NUMBER, code, null, PHONE))))
                .isEqualTo(new AuthenticationFailure.AccountLocked());
        assertThat(count("identity.sessions WHERE account_id = '" + accountId + "' AND revoked_at IS NULL")).isOne();
    }

    @Test
    void sendLoginCodeShouldStoreKeyedHash() {
        service.sendLoginCode(NUMBER);
        String code = sms.firstCode(NUMBER);

        String stored = jdbc.queryForObject("SELECT code_hash FROM identity.otp_codes", String.class);
        assertThat(stored).hasSize(64).doesNotContain(code);
        assertThat(jdbc.queryForObject("SELECT encode(sha256(convert_to(?, 'UTF8')), 'hex')", String.class, code))
                .isNotEqualTo(stored);
    }

    @Test
    void loginWithCodeWhenSameCodeUsedTwiceAtOnceShouldStartOneSession() throws Exception {
        service.sendLoginCode(NUMBER);
        String code = sms.firstCode(NUMBER);

        Future<Result<OtpLogin, AuthenticationFailure>> second =
                new TransactionTemplate(transactionManager).execute(status -> {
                    successOf(service.loginWithCode(new OtpLoginCommand(NUMBER, code, null, PHONE)));
                    Future<Result<OtpLogin, AuthenticationFailure>> waiting = otherRequest.submit(
                            () -> service.loginWithCode(new OtpLoginCommand(NUMBER, code, null, PHONE)));
                    awaitBlockedQuery();
                    return waiting;
                });

        assertThat(failureOf(second.get(10, TimeUnit.SECONDS)))
                .isEqualTo(new AuthenticationFailure.InvalidOrExpiredCode());
        assertThat(count("identity.sessions WHERE account_id = '" + accountId + "' AND revoked_at IS NULL"))
                .isEqualTo(2);
    }

    @Test
    void deleteExpiredShouldDeleteCodesOneDayAfterExpiry() {
        service.sendLoginCode(NUMBER);
        sms.firstCode(NUMBER);
        clock.moveBy(Duration.ofMinutes(5).plus(Duration.ofDays(1)).minusSeconds(1));
        assertThat(cleanup.deleteExpired()).isZero();

        clock.moveBy(Duration.ofSeconds(2));

        assertThat(cleanup.deleteExpired()).isOne();
        assertThat(count("identity.otp_codes")).isZero();
    }

    private void awaitBlockedQuery() {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (jdbc.queryForObject("SELECT count(*) FROM pg_locks WHERE NOT granted", Integer.class) == 0) {
            if (System.nanoTime() > deadline) {
                throw new AssertionError("the other login never waited for the first one's lock");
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

        /** Postgres keeps microseconds, so the clock starts on a whole microsecond and times read back match. */
        @Bean
        MovableClock clock() {
            return new MovableClock(Instant.now().truncatedTo(ChronoUnit.MICROS));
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

        @Bean
        @Primary
        RecordingSmsSender recordingSmsSender() {
            return new RecordingSmsSender();
        }
    }
}
