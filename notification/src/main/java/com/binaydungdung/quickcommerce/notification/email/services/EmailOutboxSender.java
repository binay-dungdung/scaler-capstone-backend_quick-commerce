package com.binaydungdung.quickcommerce.notification.email.services;

import com.binaydungdung.quickcommerce.notification.email.configs.EmailOutboxProperties;
import com.binaydungdung.quickcommerce.notification.email.exceptions.EmailRejectedException;
import com.binaydungdung.quickcommerce.notification.email.models.OutboxEmail;
import com.binaydungdung.quickcommerce.notification.email.repositories.OutboxEmailRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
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
 * <p>
 * One run sends everything that is due over one connection, opened only once there is something to send. If the
 * provider cannot be reached, or the connection closes on a failure, the emails not tried yet are put back without
 * using up an attempt, and this instance claims nothing more until pauseAfterFailure has passed.
 * <p>
 * Counters: notification.email.outbox.sent, notification.email.outbox.retries (a failed attempt that will be tried again),
 * notification.email.outbox.given.up with reason rejected or no-attempts-left, and notification.email.outbox.pauses.
 */
public class EmailOutboxSender {

    private static final Logger log = LoggerFactory.getLogger(EmailOutboxSender.class);

    private final OutboxEmailRepository outbox;
    private final EmailSender emailSender;
    private final TransactionTemplate transaction;
    private final EmailOutboxProperties properties;
    private final Clock clock;
    private final Counter sentCounter;
    private final Counter retryCounter;
    private final Counter rejectedCounter;
    private final Counter noAttemptsLeftCounter;
    private final Counter pauseCounter;

    private volatile Instant pausedUntil = Instant.MIN;

    public EmailOutboxSender(OutboxEmailRepository outbox, EmailSender emailSender, TransactionTemplate transaction,
                             EmailOutboxProperties properties, MeterRegistry meters, Clock clock) {
        this.outbox = outbox;
        this.emailSender = emailSender;
        this.transaction = transaction;
        this.properties = properties;
        this.clock = clock;
        this.sentCounter = Counter.builder("notification.email.outbox.sent")
                .description("Emails the provider took").register(meters);
        this.retryCounter = Counter.builder("notification.email.outbox.retries")
                .description("Failed attempts that will be tried again").register(meters);
        this.rejectedCounter = givenUpCounter(meters, "rejected");
        this.noAttemptsLeftCounter = givenUpCounter(meters, "no-attempts-left");
        this.pauseCounter = Counter.builder("notification.email.outbox.pauses")
                .description("Times sending stopped because the email provider could not be used").register(meters);
    }

    private static Counter givenUpCounter(MeterRegistry meters, String reason) {
        return Counter.builder("notification.email.outbox.given.up")
                .description("Emails the outbox stopped trying to send")
                .tag("reason", reason)
                .register(meters);
    }

    @Scheduled(fixedDelayString = "${notification.email.outbox.interval:PT2S}",
            initialDelayString = "${notification.email.outbox.interval:PT2S}")
    public void runOnSchedule() {
        sendDue();
    }

    /** Sends every email that is due and returns how many were sent. */
    public int sendDue() {
        if (clock.instant().isBefore(pausedUntil)) {
            return 0;
        }
        int sent = 0;
        EmailConnection connection = null;
        try {
            List<OutboxEmail> claimed;
            do {
                claimed = claimDue();
                if (claimed.isEmpty()) {
                    break;
                }
                if (connection == null) {
                    try {
                        connection = emailSender.connect();
                    } catch (RuntimeException e) {
                        pause(claimed, "could not be reached", e);
                        return sent;
                    }
                }
                for (int i = 0; i < claimed.size(); i++) {
                    if (!connection.isOpen()) {
                        pause(claimed.subList(i, claimed.size()), "closed the connection", null);
                        return sent;
                    }
                    if (send(claimed.get(i), connection)) {
                        sent++;
                    }
                }
            } while (claimed.size() == properties.batchSize() && connection.isOpen());
            if (connection != null && !connection.isOpen()) {
                pause(List.of(), "closed the connection", null);
            }
        } finally {
            if (connection != null) {
                connection.close();
            }
        }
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

    private boolean send(OutboxEmail email, EmailConnection connection) {
        try {
            connection.send(email.toMessage());
        } catch (EmailRejectedException e) {
            giveUp(email, e, rejectedCounter, "the email was rejected");
            return false;
        } catch (RuntimeException e) {
            recordFailure(email, e);
            return false;
        }
        outbox.deleteSent(email.getId(), email.getAttempts());
        sentCounter.increment();
        log.info("email outbox sent id={} attempt={}", email.getId(), email.getAttempts());
        return true;
    }

    private void recordFailure(OutboxEmail email, RuntimeException e) {
        if (email.getAttempts() >= properties.maxAttempts()) {
            giveUp(email, e, noAttemptsLeftCounter, "no attempts are left");
            return;
        }
        String error = describe(e);
        Instant nextAttemptAt = clock.instant().plus(properties.retryAfter(email.getAttempts()));
        outbox.scheduleRetry(email.getId(), email.getAttempts(), nextAttemptAt, error);
        retryCounter.increment();
        log.warn("email outbox send failed id={} attempt={} nextAttemptAt={} error=\"{}\"", email.getId(),
                email.getAttempts(), nextAttemptAt, error);
    }

    private void giveUp(OutboxEmail email, RuntimeException e, Counter counter, String reason) {
        outbox.markFailed(email.getId(), email.getAttempts(), clock.instant(), describe(e));
        counter.increment();
        log.error("email outbox gave up id={} subject=\"{}\" attempts={} because {}", email.getId(),
                email.getSubject(), email.getAttempts(), reason, e);
    }

    /** Puts back the emails that were claimed but not tried, due when the pause ends, and stops claiming until then. */
    private void pause(List<OutboxEmail> notTried, String reason, RuntimeException e) {
        Instant until = clock.instant().plus(properties.pauseAfterFailure());
        notTried.forEach(email -> outbox.putBack(email.getId(), email.getAttempts(), until));
        pausedUntil = until;
        pauseCounter.increment();
        if (e == null) {
            log.warn("email outbox paused until {} because the email provider {} putBack={}", until, reason,
                    notTried.size());
        } else {
            log.warn("email outbox paused until {} because the email provider {} putBack={} error=\"{}\"", until,
                    reason, notTried.size(), describe(e));
        }
    }

    private static String describe(RuntimeException e) {
        String error = e.getMessage() == null
                ? e.getClass().getSimpleName()
                : e.getClass().getSimpleName() + ": " + e.getMessage();
        return error.length() > OutboxEmail.MAX_ERROR_LENGTH ? error.substring(0, OutboxEmail.MAX_ERROR_LENGTH) : error;
    }
}