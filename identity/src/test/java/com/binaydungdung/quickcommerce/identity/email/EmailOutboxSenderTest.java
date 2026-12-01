package com.binaydungdung.quickcommerce.identity.email;

import com.binaydungdung.quickcommerce.identity.MovableClock;
import com.binaydungdung.quickcommerce.identity.TestPostgres;
import com.binaydungdung.quickcommerce.identity.domain.OutboxEmail;
import com.binaydungdung.quickcommerce.identity.repository.OutboxEmailRepository;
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

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        TestPostgres.register(registry);
    }

    @Autowired
    private OutboxEmailRepository outbox;
    @Autowired
    private PlatformTransactionManager transactionManager;

    private final MovableClock clock = new MovableClock(NOW);
    private final ScriptedEmailSender emailSender = new ScriptedEmailSender();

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
    void moreEmailsThanOneBatchAreAllSentInOneRun() {
        for (int i = 0; i < 5; i++) {
            queue("binay+" + i + "@example.com", NOW);
        }

        assertThat(sender(2, 8).sendDue()).isEqualTo(5);
        assertThat(outbox.count()).isZero();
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
        assertThat(afterFirst.getLastError()).isEqualTo("IllegalStateException: mail server down");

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
        assertThat(failed.getLastError()).isEqualTo("IllegalStateException: mail server down");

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

        clock.moveBy(Duration.ofDays(1));
        assertThat(sender.sendDue()).isZero();
        assertThat(emailSender.attempts).isEqualTo(1);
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
        assertThat(outbox.findById(email.getId()).orElseThrow().getAttempts()).isEqualTo(2);
    }

    private EmailOutboxSender sender(int batchSize, int maxAttempts) {
        EmailOutboxProperties properties =
                new EmailOutboxProperties(null, batchSize, LEASE, maxAttempts, null, null, null);
        return new EmailOutboxSender(outbox, emailSender, new TransactionTemplate(transactionManager), properties,
                clock);
    }

    private OutboxEmail queue(String to, Instant now) {
        return outbox.save(OutboxEmail.create(
                new EmailMessage(to, "Confirm your email for Quick Commerce", "Open this link"), now));
    }

    /**
     * Fails a set number of sends, then records the rest, and can run something in the middle of a send. It can also
     * reject the next send for good, as an email server does for a recipient that does not exist.
     */
    private static class ScriptedEmailSender implements EmailSender {

        private final List<EmailMessage> sent = new ArrayList<>();
        private boolean rejectNext;
        private int failuresLeft;
        private int attempts;
        private Runnable whileSending = () -> {
        };

        void failNext(int failures) {
            failuresLeft = failures;
        }

        void rejectNext() {
            rejectNext = true;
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
                throw new IllegalStateException("mail server down");
            }
            sent.add(message);
        }
    }
}