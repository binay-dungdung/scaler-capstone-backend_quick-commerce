package com.binaydungdung.quickcommerce.identity.mobilenumber.services;

import com.binaydungdung.quickcommerce.identity.api.account.AccountDetails;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.identity.api.login.AuthenticationFailure;
import com.binaydungdung.quickcommerce.identity.api.login.AuthenticationService;
import com.binaydungdung.quickcommerce.identity.api.login.ClientInfo;
import com.binaydungdung.quickcommerce.identity.api.mobilenumber.MobileNumberService;
import com.binaydungdung.quickcommerce.identity.api.mobilenumber.VerifyMobileNumberCommand;
import com.binaydungdung.quickcommerce.identity.api.otp.OtpLoginCommand;
import com.binaydungdung.quickcommerce.identity.api.otp.OtpLoginService;
import com.binaydungdung.quickcommerce.identity.api.registration.RegisterAccountCommand;
import com.binaydungdung.quickcommerce.notification.api.EmailMessage;
import com.binaydungdung.quickcommerce.notification.email.services.EmailOutboxSender;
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

import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs adding, moving and removing a mobile number against real Postgres: the number is saved only with the right
 * code, a code for adding a number never logs in, a number moves to the account that verified it last unless it signed
 * up its own account, a login code follows the number, and every change emails the account it happened to when it
 * has an email.
 */
@SpringBootTest(properties = {
    "identity.password.bcrypt-strength=10",
    "identity.jwt.issuer=https://auth.binaydungdung.test",
    "identity.jwt.audience=quick-commerce-api"
})
class MobileNumberServiceDatabaseTest {

    private static final ClientInfo PHONE = new ClientInfo("QuickCommerce-Android/3.2", "203.0.113.7");
    private static final String EMAIL = "binay@example.com";
    private static final String OTHER_EMAIL = "binay+old-phone@example.com";
    private static final MobileNumber NUMBER = new MobileNumber("+919876543210");
    private static final MobileNumber NEW_NUMBER = new MobileNumber("+919812345678");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        TestPostgres.register(registry, "notification", "identity");
        TestRedis.register(registry);
        registry.add("identity.jwt.signing-keys[0].key-id", () -> "test-key");
        registry.add("identity.jwt.signing-keys[0].private-key", MobileNumberServiceDatabaseTest::newPrivateKeyPem);
    }

    @Autowired
    private MobileNumberService service;
    @Autowired
    private OtpLoginService otpLoginService;
    @Autowired
    private AuthenticationService authenticationService;
    @Autowired
    private RecordingSmsSender sms;
    @Autowired
    private RecordingEmailSender emails;
    @Autowired
    private EmailOutboxSender emailOutboxSender;
    @Autowired
    private MovableClock clock;
    @Autowired
    private JdbcTemplate jdbc;

    private AccountId binay;

    @BeforeEach
    void registerAccount() {
        binay = register(EMAIL);
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("TRUNCATE identity.accounts, notification.email_outbox CASCADE");
        sms.clear();
        emails.clear();
    }

    @Test
    void verifyMobileNumberWhenCodeIsRightShouldAddNumberForLogin() {
        service.sendVerificationCode(binay, NUMBER);
        String code = sms.firstCode(NUMBER);

        AccountDetails account = successOf(service.verifyMobileNumber(
                new VerifyMobileNumberCommand(binay, NUMBER, code)));

        assertThat(account.mobileNumber()).isEqualTo(NUMBER.value());
        assertThat(sms.sentTo(NUMBER).get(0).body()).contains("to add this number to your account");
        assertThat(sentTo(EMAIL)).extracting(EmailMessage::subject)
                .contains("A mobile number was added to your Quick Commerce account");
        assertThat(sentTo(EMAIL)).extracting(EmailMessage::body).last().asString()
                .contains("******3210").doesNotContain(NUMBER.value());
        otpLoginService.sendLoginCode(NUMBER);
        assertThat(successOf(otpLoginService.loginWithCode(
                new OtpLoginCommand(NUMBER, sms.codeNumber(2, NUMBER), null, PHONE))).signedUp()).isFalse();
    }

    @Test
    void verifyMobileNumberWhenCodeIsWrongShouldAddNothing() {
        service.sendVerificationCode(binay, NUMBER);
        String wrong = sms.firstCode(NUMBER).equals("000000") ? "111111" : "000000";

        assertThat(failureOf(service.verifyMobileNumber(new VerifyMobileNumberCommand(binay, NUMBER, wrong))))
                .isEqualTo(new AuthenticationFailure.InvalidOrExpiredCode());
        assertThat(mobileNumberOf(binay)).isNull();
    }

    @Test
    void verifyMobileNumberWhenCodeWasForAnotherNumberShouldAddNothing() {
        service.sendVerificationCode(binay, NUMBER);
        String code = sms.firstCode(NUMBER);

        assertThat(failureOf(service.verifyMobileNumber(new VerifyMobileNumberCommand(binay, NEW_NUMBER, code))))
                .isEqualTo(new AuthenticationFailure.InvalidOrExpiredCode());
        successOf(service.verifyMobileNumber(new VerifyMobileNumberCommand(binay, NUMBER, code)));
    }

    @Test
    void loginWithCodeWhenCodeIsForAddingNumberShouldFail() {
        addNumber(binay, NUMBER);
        clock.moveBy(Duration.ofMinutes(1));
        service.sendVerificationCode(binay, NUMBER);
        String addCode = sms.codeNumber(2, NUMBER);

        assertThat(failureOf(otpLoginService.loginWithCode(new OtpLoginCommand(NUMBER, addCode, null, PHONE))))
                .isEqualTo(new AuthenticationFailure.InvalidOrExpiredCode());
    }

    @Test
    void verifyMobileNumberWhenNumberBelongsToAnotherAccountShouldMoveItAndEmailOldAccount() {
        AccountId oldPhoneOwner = register(OTHER_EMAIL);
        addNumber(oldPhoneOwner, NUMBER);
        otpLoginService.sendLoginCode(NUMBER);
        String loginCodeSentBeforeTheMove = sms.codeNumber(2, NUMBER);

        service.sendVerificationCode(binay, NUMBER);
        successOf(service.verifyMobileNumber(new VerifyMobileNumberCommand(binay, NUMBER, sms.codeNumber(3, NUMBER))));

        assertThat(mobileNumberOf(binay)).isEqualTo(NUMBER.value());
        assertThat(mobileNumberOf(oldPhoneOwner)).isNull();
        assertThat(sentTo(OTHER_EMAIL)).extracting(EmailMessage::body).last().asString()
                .contains("was verified by another Quick Commerce account");
        long oldOwnerSessions = activeSessionsOf(oldPhoneOwner);
        successOf(otpLoginService.loginWithCode(
                new OtpLoginCommand(NUMBER, loginCodeSentBeforeTheMove, null, PHONE)));
        assertThat(activeSessionsOf(binay)).isEqualTo(2);
        assertThat(activeSessionsOf(oldPhoneOwner)).isEqualTo(oldOwnerSessions);
    }

    @Test
    void loginWithCodeWhenNumberWasChangedShouldSignUpOldNumber() {
        addNumber(binay, NUMBER);
        otpLoginService.sendLoginCode(NUMBER);
        String oldNumberCode = sms.codeNumber(2, NUMBER);

        addNumber(binay, NEW_NUMBER);

        assertThat(mobileNumberOf(binay)).isEqualTo(NEW_NUMBER.value());
        assertThat(failureOf(otpLoginService.loginWithCode(new OtpLoginCommand(NUMBER, oldNumberCode, null, PHONE))))
                .isEqualTo(new AuthenticationFailure.DisplayNameRequired());
    }

    @Test
    void verifyMobileNumberWhenNumberHasOwnAccountShouldRefuse() {
        AccountId phoneOnly = signUp(NUMBER);

        service.sendVerificationCode(binay, NUMBER);
        assertThat(failureOf(service.verifyMobileNumber(
                new VerifyMobileNumberCommand(binay, NUMBER, sms.codeNumber(2, NUMBER)))))
                .isEqualTo(new AuthenticationFailure.MobileNumberHasOwnAccount());

        assertThat(mobileNumberOf(phoneOnly)).isEqualTo(NUMBER.value());
        assertThat(mobileNumberOf(binay)).isNull();
    }

    @Test
    void removeMobileNumberWhenAccountHasNoEmailShouldRefuse() {
        AccountId phoneOnly = signUp(NUMBER);

        assertThat(failureOf(service.removeMobileNumber(phoneOnly)))
                .isEqualTo(new AuthenticationFailure.MobileNumberNeededToLogIn());
        addNumber(phoneOnly, NEW_NUMBER);

        assertThat(mobileNumberOf(phoneOnly)).isEqualTo(NEW_NUMBER.value());
        assertThat(count("notification.email_outbox")).isZero();
    }

    @Test
    void sendVerificationCodeWhenCountryNotAllowedShouldSendNothing() {
        MobileNumber foreign = new MobileNumber("+14155550123");

        assertThat(failureOf(service.sendVerificationCode(binay, foreign)))
                .isEqualTo(new AuthenticationFailure.CountryNotSupported(List.of("+91")));
        assertThat(count("identity.otp_codes")).isZero();
    }

    @Test
    void verifyMobileNumberWhenSameNumberAgainShouldSendNoEmail() {
        addNumber(binay, NUMBER);
        int emailsBefore = sentTo(EMAIL).size();
        clock.moveBy(Duration.ofMinutes(1));

        service.sendVerificationCode(binay, NUMBER);
        successOf(service.verifyMobileNumber(new VerifyMobileNumberCommand(binay, NUMBER, sms.codeNumber(2, NUMBER))));

        assertThat(sentTo(EMAIL)).hasSize(emailsBefore);
    }

    @Test
    void removeMobileNumberShouldStopOtpLoginAndEmailAccount() {
        addNumber(binay, NUMBER);
        otpLoginService.sendLoginCode(NUMBER);
        String loginCode = sms.codeNumber(2, NUMBER);

        assertThat(successOf(service.removeMobileNumber(binay))).isTrue();

        assertThat(mobileNumberOf(binay)).isNull();
        assertThat(failureOf(otpLoginService.loginWithCode(new OtpLoginCommand(NUMBER, loginCode, null, PHONE))))
                .isEqualTo(new AuthenticationFailure.DisplayNameRequired());
        assertThat(sentTo(EMAIL)).extracting(EmailMessage::subject).last()
                .isEqualTo("The mobile number was removed from your Quick Commerce account");
        assertThat(successOf(service.removeMobileNumber(binay))).isFalse();
    }

    private void addNumber(AccountId accountId, MobileNumber number) {
        int before = sms.sentTo(number).size();
        service.sendVerificationCode(accountId, number);
        successOf(service.verifyMobileNumber(
                new VerifyMobileNumberCommand(accountId, number, sms.codeNumber(before + 1, number))));
    }

    private AccountId signUp(MobileNumber number) {
        int before = sms.sentTo(number).size();
        otpLoginService.sendLoginCode(number);
        successOf(otpLoginService.loginWithCode(
                new OtpLoginCommand(number, sms.codeNumber(before + 1, number), "Binay", PHONE)));
        clock.moveBy(Duration.ofMinutes(1));
        return new AccountId(jdbc.queryForObject("SELECT id FROM identity.accounts WHERE mobile_number = ?",
                UUID.class, number.value()));
    }

    private AccountId register(String email) {
        successOf(authenticationService.register(new RegisterAccountCommand(email, "long-enough", "Binay", PHONE)));
        return new AccountId(jdbc.queryForObject("SELECT id FROM identity.accounts WHERE email = ?", UUID.class,
                email));
    }

    private long activeSessionsOf(AccountId accountId) {
        return count("identity.sessions WHERE revoked_at IS NULL AND account_id = '" + accountId.value() + "'");
    }

    private long count(String tableAndCondition) {
        return jdbc.queryForObject("SELECT count(*) FROM " + tableAndCondition, Long.class);
    }

    private String mobileNumberOf(AccountId accountId) {
        return jdbc.queryForObject("SELECT mobile_number FROM identity.accounts WHERE id = ?", String.class,
                accountId.value());
    }

    private List<EmailMessage> sentTo(String email) {
        emailOutboxSender.sendDue();
        return emails.sentTo(email);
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
