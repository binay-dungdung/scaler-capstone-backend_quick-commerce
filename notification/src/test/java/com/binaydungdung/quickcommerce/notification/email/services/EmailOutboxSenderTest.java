package com.binaydungdung.quickcommerce.notification.email.services;

import com.binaydungdung.quickcommerce.notification.api.EmailMessage;
import com.binaydungdung.quickcommerce.notification.email.configs.EmailOutboxProperties;
import com.binaydungdung.quickcommerce.notification.email.exceptions.EmailRejectedException;
import com.binaydungdung.quickcommerce.notification.email.models.OutboxEmail;
import com.binaydungdung.quickcommerce.notification.email.repositories.OutboxEmailRepository;
import com.binaydungdung.quickcommerce.shared.testing.MovableClock;
import com.binaydungdung.quickcommerce.shared.testing.TestPostgres;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs against real Postgres without a test transaction, because what matters is what each step commits and how two
 * senders share the rows through SKIP LOCKED.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class EmailOutboxSenderTest {

    private static final Instant NOW = Instant.parse("2026-11-30T10:00:00Z");
    private static final Duration LEASE = Duration.ofMinutes(5);
    private static final Duration PAUSE = Duration.ofSeconds(30);

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        TestPostgres.register(registry, "notification");
    }

    @Autowired
    private OutboxEmailRepository outbox;
    @Autowired
    private PlatformTransactionManager transactionManager;

    private final MovableClock clock = new MovableClock(NOW);
    private final ScriptedEmailSender emailSender = new ScriptedEmailSender();
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();

    @AfterEach
    void cleanUp() {
        outbox.deleteAll();
    }

    @Test
    void dueEmailsAreSentAndThenDeleted() {
        queue("binay@example.com", NOW);
        queue("binay+2@example.com", NOW.minusSeconds(60));

        int sent = sender(20, 8).sendDue();

        assertThat(sent).isEqualTo(2);
        assertThat(emailSender.sent).extracting(EmailMessage::to)
                .containsExactly("binay+2@example.com", "binay@example.com");
        assertThat(outbox.count()).isZero();
        assertThat(count("notification.email.outbox.sent")).isEqualTo(2);
    }

    @Test
    void anEmailThatIsNotDueYetIsLeftAlone() {
        OutboxEmail later = queue("binay@example.com", NOW.plusSeconds(1));

        assertThat(sender(20, 8).sendDue()).isZero();

        assertThat(emailSender.sent).isEmpty();
        assertThat(outbox.findById(later.getId())).get()
                .extracting(OutboxEmail::getAttempts).isEqualTo(0);
    }

    @Test
    void noConnectionIsOpenedWhenNothingIsDue() {
        queue("binay@example.com", NOW.plusSeconds(1));

        sender(20, 8).sendDue();

        assertThat(emailSender.connections).isZero();
    }

    @Test
    void moreEmailsThanOneBatchAreAllSentInOneRunOverOneConnection() {
        for (int i = 0; i < 5; i++) {
            queue("binay+" + i + "@example.com", NOW);
        }

        assertThat(sender(2, 8).sendDue()).isEqualTo(5);
        assertThat(outbox.count()).isZero();
        assertThat(emailSender.connections).isOne();
        assertThat(emailSender.openConnections).isZero();
    }

    @Test
    void aFailedSendIsTriedAgainLaterWithALongerWaitEachTime() {
        OutboxEmail email = queue("binay@example.com", NOW);
        emailSender.failNext(2);
        EmailOutboxSender sender = sender(20, 8);

        assertThat(sender.sendDue()).isZero();
        OutboxEmail afterFirst = outbox.findById(email.getId()).orElseThrow();
        assertThat(afterFirst.getAttempts()).isEqualTo(1);
        assertThat(afterFirst.getNextAttemptAt()).isEqualTo(NOW.plusSeconds(30));
        assertThat(afterFirst.getLastError()).isEqualTo("IllegalStateException: mail server busy");

        clock.moveBy(Duration.ofSeconds(29));
        assertThat(sender.sendDue()).isZero();
        assertThat(outbox.findById(email.getId()).orElseThrow().getAttempts()).isEqualTo(1);

        clock.moveBy(Duration.ofSeconds(1));
        assertThat(sender.sendDue()).isZero();
        assertThat(outbox.findById(email.getId()).orElseThrow().getNextAttemptAt())
                .isEqualTo(NOW.plusSeconds(30).plus(Duration.ofMinutes(1)));

        clock.moveBy(Duration.ofMinutes(1));
        assertThat(sender.sendDue()).isOne();
        assertThat(emailSender.sent).extracting(EmailMessage::to).containsExactly("binay@example.com");
        assertThat(outbox.count()).isZero();
        assertThat(count("notification.email.outbox.retries")).isEqualTo(2);
        assertThat(count("notification.email.outbox.pauses")).isZero();
    }

    @Test
    void oneFailedEmailDoesNotStopTheOthersInTheBatch() {
        queue("binay@example.com", NOW.minusSeconds(1));
        queue("binay+2@example.com", NOW);
        emailSender.failNext(1);

        assertThat(sender(20, 8).sendDue()).isOne();

        assertThat(emailSender.sent).extracting(EmailMessage::to).containsExactly("binay+2@example.com");
        assertThat(emailSender.connections).isOne();
    }

    @Test
    void afterTheLastAttemptTheOutboxGivesUpAndErasesTheBody() {
        OutboxEmail email = queue("binay@example.com", NOW);
        emailSender.failNext(Integer.MAX_VALUE);
        EmailOutboxSender sender = sender(20, 2);

        sender.sendDue();
        clock.moveBy(Duration.ofSeconds(30));
        sender.sendDue();

        OutboxEmail failed = outbox.findById(email.getId()).orElseThrow();
        assertThat(failed.getAttempts()).isEqualTo(2);
        assertThat(failed.getFailedAt()).isEqualTo(clock.instant());
        assertThat(failed.getBody()).isNull();
        assertThat(failed.getSubject()).isEqualTo("Confirm your email for Quick Commerce");
        assertThat(failed.getLastError()).isEqualTo("IllegalStateException: mail server busy");
        assertThat(count("notification.email.outbox.given.up", "no-attempts-left")).isOne();
        assertThat(count("notification.email.outbox.given.up", "rejected")).isZero();

        clock.moveBy(Duration.ofDays(1));
        assertThat(sender.sendDue()).isZero();
        assertThat(emailSender.attempts).isEqualTo(2);
    }

    @Test
    void anEmailTheServerRejectedIsGivenUpOnAtOnce() {
        OutboxEmail email = queue("binay@example.com", NOW);
        emailSender.rejectNext();
        EmailOutboxSender sender = sender(20, 8);

        assertThat(sender.sendDue()).isZero();

        OutboxEmail failed = outbox.findById(email.getId()).orElseThrow();
        assertThat(failed.getAttempts()).isEqualTo(1);
        assertThat(failed.getFailedAt()).isEqualTo(NOW);
        assertThat(failed.getBody()).isNull();
        assertThat(failed.getLastError())
                .isEqualTo("EmailRejectedException: Refused by the email server: 550 5.1.1 mailbox unavailable");
        assertThat(count("notification.email.outbox.given.up", "rejected")).isOne();

        clock.moveBy(Duration.ofDays(1));
        assertThat(sender.sendDue()).isZero();
        assertThat(emailSender.attempts).isEqualTo(1);
    }

    @Test
    void whenTheProviderCannotBeReachedTheEmailsArePutBackWithoutUsingAnAttempt() {
        OutboxEmail first = queue("binay@example.com", NOW);
        OutboxEmail second = queue("binay+2@example.com", NOW);
        emailSender.failToConnectNext(1);
        EmailOutboxSender sender = sender(20, 8);

        assertThat(sender.sendDue()).isZero();

        assertThat(emailSender.attempts).isZero();
        assertThat(outbox.findAllById(List.of(first.getId(), second.getId()))).allSatisfy(email -> {
            assertThat(email.getAttempts()).isZero();
            assertThat(email.getNextAttemptAt()).isEqualTo(NOW.plus(PAUSE));
            assertThat(email.getFailedAt()).isNull();
        });
        assertThat(count("notification.email.outbox.pauses")).isOne();

        clock.moveBy(PAUSE);
        assertThat(sender.sendDue()).isEqualTo(2);
        assertThat(outbox.count()).isZero();
    }

    @Test
    void afterAPauseTheSenderClaimsNothingUntilThePauseEnds() {
        queue("binay@example.com", NOW);
        emailSender.failToConnectNext(1);
        EmailOutboxSender sender = sender(20, 8);
        sender.sendDue();
        OutboxEmail queuedDuringPause = queue("binay+2@example.com", NOW);

        clock.moveBy(PAUSE.minusSeconds(1));
        assertThat(sender.sendDue()).isZero();
        assertThat(emailSender.connections).isOne();
        assertThat(outbox.findById(queuedDuringPause.getId()).orElseThrow().getAttempts()).isZero();

        clock.moveBy(Duration.ofSeconds(1));
        assertThat(sender.sendDue()).isEqualTo(2);
    }

    @Test
    void whenTheConnectionClosesTheEmailsNotTriedYetArePutBack() {
        OutboxEmail first = queue("binay@example.com", NOW.minusSeconds(2));
        OutboxEmail second = queue("binay+2@example.com", NOW.minusSeconds(1));
        OutboxEmail third = queue("binay+3@example.com", NOW);
        emailSender.closeConnectionOnNextFailure();
        emailSender.failNext(1);

        assertThat(sender(20, 8).sendDue()).isZero();

        OutboxEmail tried = outbox.findById(first.getId()).orElseThrow();
        assertThat(tried.getAttempts()).isEqualTo(1);
        assertThat(tried.getNextAttemptAt()).isEqualTo(NOW.plusSeconds(30));
        assertThat(outbox.findAllById(List.of(second.getId(), third.getId()))).allSatisfy(email -> {
            assertThat(email.getAttempts()).isZero();
            assertThat(email.getNextAttemptAt()).isEqualTo(NOW.plus(PAUSE));
        });
        assertThat(emailSender.attempts).isOne();
        assertThat(emailSender.openConnections).isZero();
        assertThat(count("notification.email.outbox.pauses")).isOne();
    }

    @Test
    void aConnectionThatClosesOnTheLastEmailStillPausesTheSender() {
        queue("binay@example.com", NOW);
        emailSender.closeConnectionOnNextFailure();
        emailSender.failNext(1);
        EmailOutboxSender sender = sender(20, 8);
        sender.sendDue();
        queue("binay+2@example.com", NOW);

        assertThat(sender.sendDue()).isZero();
        assertThat(emailSender.connections).isOne();
        assertThat(count("notification.email.outbox.pauses")).isOne();
    }

    @Test
    void anotherSenderSkipsAnEmailThatIsBeingSent() {
        queue("binay@example.com", NOW);
        EmailOutboxSender other = sender(20, 8);
        List<Integer> sentByOther = new ArrayList<>();
        emailSender.whileSending(() -> sentByOther.add(other.sendDue()));

        assertThat(sender(20, 8).sendDue()).isOne();

        assertThat(sentByOther).containsExactly(0);
        assertThat(emailSender.sent).hasSize(1);
    }

    @Test
    void anEmailClaimedByASenderThatStoppedIsSentAgainWhenTheLeaseEnds() {
        OutboxEmail email = queue("binay@example.com", NOW);
        EmailOutboxSender stopped = sender(20, 8);
        assertThat(stopped.claimDue()).hasSize(1);

        EmailOutboxSender other = sender(20, 8);
        assertThat(other.sendDue()).isZero();

        clock.moveBy(LEASE);
        assertThat(other.sendDue()).isOne();
        assertThat(emailSender.sent).hasSize(1);
        assertThat(outbox.findById(email.getId())).isEmpty();
    }

    @Test
    void aLateResultFromASenderWhoseLeaseEndedChangesNothing() {
        OutboxEmail email = queue("binay@example.com", NOW);
        sender(20, 8).claimDue();
        clock.moveBy(LEASE);
        sender(20, 8).claimDue();

        assertThat(outbox.deleteSent(email.getId(), 1)).isZero();
        assertThat(outbox.scheduleRetry(email.getId(), 1, NOW, "late")).isZero();
        assertThat(outbox.markFailed(email.getId(), 1, NOW, "late")).isZero();
        assertThat(outbox.putBack(email.getId(), 1, NOW)).isZero();
        assertThat(outbox.findById(email.getId()).orElseThrow().getAttempts()).isEqualTo(2);
    }

    private EmailOutboxSender sender(int batchSize, int maxAttempts) {
        EmailOutboxProperties properties =
                new EmailOutboxProperties(null, batchSize, LEASE, maxAttempts, null, null, PAUSE, null, null);
        return new EmailOutboxSender(outbox, emailSender, new TransactionTemplate(transactionManager), properties,
                meters, clock);
    }

    private OutboxEmail queue(String to, Instant now) {
        return outbox.save(OutboxEmail.create(
                new EmailMessage(to, "Confirm your email for Quick Commerce", "Open this link"), now));
    }

    private double count(String name) {
        return meters.get(name).counter().count();
    }

    private double count(String name, String reason) {
        return meters.get(name).tag("reason", reason).counter().count();
    }

    /**
     * Fails a set number of sends, then records the rest, and can run something in the middle of a send. It can also
     * reject the next send for good, as an email server does for a recipient that does not exist, refuse the next
     * connections, or close the connection on the next failure, as a server does when it goes down.
     */
    private static class ScriptedEmailSender implements EmailSender {

        private final List<EmailMessage> sent = new ArrayList<>();
        private boolean rejectNext;
        private boolean closeOnNextFailure;
        private int failuresLeft;
        private int connectFailuresLeft;
        private int attempts;
        private int connections;
        private int openConnections;
        private Runnable whileSending = () -> {
        };

        void failNext(int failures) {
            failuresLeft = failures;
        }

        void rejectNext() {
            rejectNext = true;
        }

        void failToConnectNext(int failures) {
            connectFailuresLeft = failures;
        }

        void closeConnectionOnNextFailure() {
            closeOnNextFailure = true;
        }

        void whileSending(Runnable action) {
            whileSending = action;
        }

        @Override
        public void send(EmailMessage message) {
            attempts++;
            whileSending.run();
            if (rejectNext) {
                rejectNext = false;
                throw new EmailRejectedException("Refused by the email server: 550 5.1.1 mailbox unavailable", null);
            }
            if (failuresLeft > 0) {
                failuresLeft--;
                throw new IllegalStateException("mail server busy");
            }
            sent.add(message);
        }

        @Override
        public EmailConnection connect() {
            connections++;
            if (connectFailuresLeft > 0) {
                connectFailuresLeft--;
                throw new IllegalStateException("Connection refused");
            }
            openConnections++;
            return new EmailConnection() {

                private boolean open = true;

                @Override
                public void send(EmailMessage message) {
                    try {
                        ScriptedEmailSender.this.send(message);
                    } catch (IllegalStateException e) {
                        if (closeOnNextFailure) {
                            closeOnNextFailure = false;
                            close();
                        }
                        throw e;
                    }
                }

                @Override
                public boolean isOpen() {
                    return open;
                }

                @Override
                public void close() {
                    if (open) {
                        open = false;
                        openConnections--;
                    }
                }
            };
        }
    }
}