package com.binaydungdung.quickcommerce.notification.sms.services;

import com.binaydungdung.quickcommerce.notification.api.SmsMessage;
import com.binaydungdung.quickcommerce.notification.api.SmsService;
import com.binaydungdung.quickcommerce.notification.sms.exceptions.SmsRejectedException;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Sends an SMS on a background thread once the caller's transaction commits. A code is sent only if the row that can
 * check it was saved, and the request does not wait for the provider, so a number with an account answers as fast as
 * one without. There is no retry: a code lives for minutes, and a person who gets nothing asks again.
 *
 * <p>Unlike emails, SMS do not go through an outbox table, because the outbox would have to keep the code in plain
 * text until it is sent, next to the hash that is there to protect it.
 *
 * <p>The counter notification.sms.sent is tagged with the outcome: sent, rejected (the provider refused the message),
 * failed (the provider could not be reached) or dropped (the queue was full).
 */
public class BackgroundSmsSender implements SmsService {

    private static final Logger log = LoggerFactory.getLogger(BackgroundSmsSender.class);

    private final SmsSender sender;
    private final ThreadPoolTaskExecutor executor;
    private final Counter sent;
    private final Counter rejected;
    private final Counter failed;
    private final Counter dropped;

    public BackgroundSmsSender(SmsSender sender, ThreadPoolTaskExecutor executor, MeterRegistry meters) {
        this.sender = sender;
        this.executor = executor;
        this.sent = counter(meters, "sent");
        this.rejected = counter(meters, "rejected");
        this.failed = counter(meters, "failed");
        this.dropped = counter(meters, "dropped");
    }

    /** Unit tests call this without a transaction, so the SMS is handed to the executor at once. */
    @Override
    public void sendAfterCommit(SmsMessage message) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            submit(message);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                submit(message);
            }
        });
    }

    /** Stops taking new SMS and waits for the queued ones, as long as the executor was told to. */
    public void shutdown() {
        executor.shutdown();
    }

    private void submit(SmsMessage message) {
        try {
            executor.execute(() -> send(message));
        } catch (TaskRejectedException e) {
            dropped.increment();
            log.warn("SMS queue is full, so the SMS to {} was dropped", message.to().masked());
        }
    }

    private void send(SmsMessage message) {
        try {
            sender.send(message);
            sent.increment();
        } catch (SmsRejectedException e) {
            rejected.increment();
            log.warn("SMS to {} was refused: {}", message.to().masked(), e.getMessage());
        } catch (RuntimeException e) {
            failed.increment();
            log.error("SMS to {} could not be sent: {}", message.to().masked(), e.getMessage());
        }
    }

    private static Counter counter(MeterRegistry meters, String outcome) {
        return Counter.builder("notification.sms.sent")
                .description("SMS handed to the provider, by outcome")
                .tag("outcome", outcome)
                .register(meters);
    }
}
