package com.binaydungdung.quickcommerce.identity.email;

import com.binaydungdung.quickcommerce.identity.TestMailpit;
import com.binaydungdung.quickcommerce.identity.TestMailpit.ReceivedEmail;
import jakarta.mail.internet.InternetAddress;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSenderImpl;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.security.cert.CertPathBuilderException;
import java.time.Duration;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

/**
 * Sends through a real SMTP server, Mailpit, with the mail.smtp settings the server sets in application.yml. Mailpit
 * can answer a command with a chosen error code, which is how a refused recipient or sender is tried here.
 */
class SmtpEmailSenderTest {

    private static final EmailMessage EMAIL = new EmailMessage("binay@example.com",
            "Confirm your email for Quick Commerce",
            "Open this link to finish creating your account: https://app.binaydungdung.test/register/confirm#token=abc");
    private static final int TIMEOUT_MILLIS = 500;

    private final TestMailpit mailpit = TestMailpit.open();

    @BeforeEach
    @AfterEach
    void reset() {
        mailpit.answerNormally();
        mailpit.deleteAll();
    }

    @Test
    void anEmailIsSentAsPlainTextFromTheConfiguredAddress() throws Exception {
        sender(mailSender(mailpit.host(), mailpit.smtpPort(), false)).send(EMAIL);

        assertThat(mailpit.emails()).singleElement().satisfies(email -> {
            assertThat(email.fromName()).isEqualTo("Quick Commerce");
            assertThat(email.fromAddress()).isEqualTo("no-reply@binaydungdung.test");
            assertThat(email.to()).containsExactly("binay@example.com");
            assertThat(email.subject()).isEqualTo("Confirm your email for Quick Commerce");
            assertThat(email.text().strip()).isEqualTo(EMAIL.body());
        });
    }

    @Test
    void textThatIsNotAsciiArrivesUnchanged() throws Exception {
        EmailMessage email = new EmailMessage("binay@example.com", "Namaste, Binay 🙏", "Your order costs ₹499.");

        sender(mailSender(mailpit.host(), mailpit.smtpPort(), false)).send(email);

        assertThat(mailpit.emails()).singleElement().satisfies(received -> {
            assertThat(received.subject()).isEqualTo("Namaste, Binay 🙏");
            assertThat(received.text().strip()).isEqualTo("Your order costs ₹499.");
        });
    }

    @Test
    void aRecipientRefusedWithA5xxCodeIsRejectedForGood() throws Exception {
        mailpit.answerRecipientsWith(550);

        assertThatThrownBy(() -> sender(mailSender(mailpit.host(), mailpit.smtpPort(), false)).send(EMAIL))
                .isInstanceOf(EmailRejectedException.class)
                .hasMessageStartingWith("Refused by the email server: 550");
        assertThat(mailpit.emails()).isEmpty();
    }

    @Test
    void aRecipientRefusedWithA4xxCodeMayWorkLater() throws Exception {
        mailpit.answerRecipientsWith(451);

        Throwable failure = catchThrowable(
                () -> sender(mailSender(mailpit.host(), mailpit.smtpPort(), false)).send(EMAIL));

        assertThat(failure).isInstanceOf(MailSendException.class).isNotInstanceOf(EmailRejectedException.class);
    }

    @Test
    void aRefusedSenderPointsAtOurSettingsSoItMayWorkLater() throws Exception {
        mailpit.answerSenderWith(550);

        Throwable failure = catchThrowable(
                () -> sender(mailSender(mailpit.host(), mailpit.smtpPort(), false)).send(EMAIL));

        assertThat(failure).isInstanceOf(MailSendException.class).isNotInstanceOf(EmailRejectedException.class);
    }

    @Test
    void anAddressThatIsNotValidIsRejectedWithoutContactingTheServer() throws Exception {
        EmailMessage email = new EmailMessage("binay@example.com\r\nBcc: binay+copy@example.com", "Subject", "Body");

        assertThatThrownBy(() -> sender(mailSender(mailpit.host(), mailpit.smtpPort(), false)).send(email))
                .isInstanceOf(EmailRejectedException.class)
                .hasMessageStartingWith("The email could not be written");
        assertThat(mailpit.emails()).isEmpty();
    }

    @Test
    void aServerThatIsDownMayWorkLater() throws Exception {
        int closedPort;
        try (ServerSocket socket = new ServerSocket(0)) {
            closedPort = socket.getLocalPort();
        }

        Throwable failure = catchThrowable(() -> sender(mailSender("localhost", closedPort, false)).send(EMAIL));

        assertThat(failure).isInstanceOf(MailSendException.class).isNotInstanceOf(EmailRejectedException.class);
    }

    @Test
    void aServerThatNeverAnswersTimesOut() throws Exception {
        try (ServerSocket silentServer = new ServerSocket(0)) {
            Thread acceptor = new Thread(() -> keepConnectionsOpen(silentServer));
            acceptor.setDaemon(true);
            acceptor.start();
            SmtpEmailSender sender = sender(mailSender("localhost", silentServer.getLocalPort(), false));

            Throwable failure = assertTimeoutPreemptively(Duration.ofSeconds(5),
                    () -> catchThrowable(() -> sender.send(EMAIL)));

            assertThat(failure).isInstanceOf(MailSendException.class).isNotInstanceOf(EmailRejectedException.class)
                    .hasRootCauseInstanceOf(SocketTimeoutException.class);
            acceptor.interrupt();
        }
    }

    @Test
    void withStartTlsRequiredNothingIsSentToAServerThatDoesNotOfferIt() throws Exception {
        Throwable failure = catchThrowable(
                () -> sender(mailSender(mailpit.host(), mailpit.smtpPort(), true)).send(EMAIL));

        assertThat(failure).isInstanceOf(MailSendException.class).isNotInstanceOf(EmailRejectedException.class)
                .hasMessageContaining("STARTTLS is required");
        assertThat(mailpit.emails()).isEmpty();
    }

    @Test
    void anEmailIsSentOverStartTlsAfterLoggingIn() throws Exception {
        TestMailpit secured = TestMailpit.withLogin();
        secured.deleteAll();
        JavaMailSenderImpl mailSender = mailSender(secured.host(), secured.smtpPort(), true);
        mailSender.setUsername(TestMailpit.USERNAME);
        mailSender.setPassword(TestMailpit.PASSWORD);
        mailSender.getJavaMailProperties().put("mail.smtp.ssl.trust", secured.host());

        sender(mailSender).send(EMAIL);

        assertThat(secured.emails()).extracting(ReceivedEmail::subject)
                .containsExactly("Confirm your email for Quick Commerce");
    }

    @Test
    void aWrongPasswordPointsAtOurSettingsSoItMayWorkLater() throws Exception {
        TestMailpit secured = TestMailpit.withLogin();
        JavaMailSenderImpl mailSender = mailSender(secured.host(), secured.smtpPort(), true);
        mailSender.setUsername(TestMailpit.USERNAME);
        mailSender.setPassword("wrong-password");
        mailSender.getJavaMailProperties().put("mail.smtp.ssl.trust", secured.host());

        Throwable failure = catchThrowable(() -> sender(mailSender).send(EMAIL));

        assertThat(failure).isInstanceOf(MailAuthenticationException.class);
    }

    @Test
    void theServerCertificateMustBeTrusted() throws Exception {
        TestMailpit secured = TestMailpit.withLogin();
        secured.deleteAll();
        JavaMailSenderImpl mailSender = mailSender(secured.host(), secured.smtpPort(), true);
        mailSender.setUsername(TestMailpit.USERNAME);
        mailSender.setPassword(TestMailpit.PASSWORD);

        Throwable failure = catchThrowable(() -> sender(mailSender).send(EMAIL));

        assertThat(failure).isInstanceOf(MailSendException.class).isNotInstanceOf(EmailRejectedException.class)
                .hasRootCauseInstanceOf(CertPathBuilderException.class);
        assertThat(secured.emails()).isEmpty();
    }

    private static SmtpEmailSender sender(JavaMailSenderImpl mailSender) throws Exception {
        return new SmtpEmailSender(mailSender, new InternetAddress("Quick Commerce <no-reply@binaydungdung.test>"));
    }

    /** The same mail.smtp settings as application.yml, with short timeouts. */
    private static JavaMailSenderImpl mailSender(String host, int port, boolean startTls) {
        JavaMailSenderImpl mailSender = new JavaMailSenderImpl();
        mailSender.setHost(host);
        mailSender.setPort(port);
        Properties properties = new Properties();
        properties.put("mail.smtp.starttls.enable", String.valueOf(startTls));
        properties.put("mail.smtp.starttls.required", String.valueOf(startTls));
        properties.put("mail.smtp.ssl.checkserveridentity", "true");
        properties.put("mail.smtp.connectiontimeout", String.valueOf(TIMEOUT_MILLIS));
        properties.put("mail.smtp.timeout", String.valueOf(TIMEOUT_MILLIS));
        properties.put("mail.smtp.writetimeout", String.valueOf(TIMEOUT_MILLIS));
        mailSender.setJavaMailProperties(properties);
        return mailSender;
    }

    /** Accepts connections and never says anything, like a server that hangs. */
    private static void keepConnectionsOpen(ServerSocket server) {
        try {
            while (!Thread.currentThread().isInterrupted()) {
                Socket ignored = server.accept();
            }
        } catch (IOException e) {
            // the test closed the server
        }
    }
}