package com.binaydungdung.quickcommerce.identity.email;

import com.binaydungdung.quickcommerce.identity.domain.OutboxEmail;
import com.binaydungdung.quickcommerce.identity.repository.OutboxEmailRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

/**
 * Sends the emails in the outbox. Every instance runs it. Claiming is a short transaction that locks due rows with
 * SKIP LOCKED and moves them forward by a lease, so two instances never claim the same email and no transaction stays
 * open while the email provider is called. Each result is written in its own statement. Delivery is at least once: if
 * an instance stops after sending but before writing the result, the email is sent again when the lease ends. An
 * email the server refused for good ({@link EmailRejectedException}) is given up on at once, without using up the
 * remaining attempts.
 */
public class EmailOutboxSender {

    private static final Logger log = LoggerFactory.getLogger(EmailOutboxSender.class);

    private final OutboxEmailRepository outbox;
    private final EmailSender emailSender;
    private final TransactionTemplate transaction;
    private final EmailOutboxProperties properties;
    private final Clock clock;

    public EmailOutboxSender(OutboxEmailRepository outbox, EmailSender emailSender, TransactionTemplate transaction,
                             EmailOutboxProperties properties, Clock clock) {
        this.outbox = outbox;
        this.emailSender = emailSender;
        this.transaction = transaction;
        this.properties = properties;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${identity.email.outbox.interval:PT2S}",
            initialDelayString = "${identity.email.outbox.interval:PT2S}")
    public void runOnSchedule() {
        sendDue();
    }

    /** Sends every email that is due and returns how many were sent. */
    public int sendDue() {
        int sent = 0;
        List<OutboxEmail> claimed;
        do {
            claimed = claimDue();
            for (OutboxEmail email : claimed) {
                if (send(email)) {
                    sent++;
                }
            }
        } while (claimed.size() == properties.batchSize());
        return sent;
    }

    List<OutboxEmail> claimDue() {
        Instant now = clock.instant();
        return transaction.execute(status -> {
            List<OutboxEmail> due = outbox.lockDue(now, properties.batchSize());
            due.forEach(email -> email.claim(now, properties.leaseFor()));
            return due;
        });
    }

    private boolean send(OutboxEmail email) {
        try {
            emailSender.send(email.toMessage());
        } catch (EmailRejectedException e) {
            giveUp(email, e, "the email was rejected");
            return false;
        } catch (RuntimeException e) {
            recordFailure(email, e);
            return false;
        }
        outbox.deleteSent(email.getId(), email.getAttempts());
        log.info("email outbox sent id={} attempt={}", email.getId(), email.getAttempts());
        return true;
    }

    private void recordFailure(OutboxEmail email, RuntimeException e) {
        if (email.getAttempts() >= properties.maxAttempts()) {
            giveUp(email, e, "no attempts are left");
            return;
        }
        String error = describe(e);
        Instant nextAttemptAt = clock.instant().plus(properties.retryAfter(email.getAttempts()));
        outbox.scheduleRetry(email.getId(), email.getAttempts(), nextAttemptAt, error);
        log.warn("email outbox send failed id={} attempt={} nextAttemptAt={} error=\"{}\"", email.getId(),
                email.getAttempts(), nextAttemptAt, error);
    }

    private void giveUp(OutboxEmail email, RuntimeException e, String reason) {
        outbox.markFailed(email.getId(), email.getAttempts(), clock.instant(), describe(e));
        log.error("email outbox gave up id={} subject=\"{}\" attempts={} because {}", email.getId(),
            email.getSubject(), email.getAttempts(), reason, e);
    }

    private static String describe(RuntimeException e) {
        String error = e.getMessage() == null
                ? e.getClass().getSimpleName()
                : e.getClass().getSimpleName() + ": " + e.getMessage();
        return error.length() > OutboxEmail.MAX_ERROR_LENGTH ? error.substring(0, OutboxEmail.MAX_ERROR_LENGTH) : error;
    }
}