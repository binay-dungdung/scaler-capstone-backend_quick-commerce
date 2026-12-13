package com.binaydungdung.quickcommerce.notification.sms.services;

import com.binaydungdung.quickcommerce.notification.api.SmsMessage;
import com.binaydungdung.quickcommerce.notification.sms.exceptions.SmsRejectedException;
import com.binaydungdung.quickcommerce.notification.testing.RecordingSmsSender;
import com.binaydungdung.quickcommerce.shared.domain.phone.MobileNumber;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class BackgroundSmsSenderTest {

    private static final MobileNumber NUMBER = new MobileNumber("+919876543210");
    private static final SmsMessage MESSAGE = new SmsMessage(NUMBER, "041977 is your Quick Commerce login code.");

    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final ThreadPoolTaskExecutor executor = executor(1, 1);

    @AfterEach
    void stopExecutor() {
        executor.shutdown();
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void sendAfterCommitShouldSendOnlyAfterCommit() {
        RecordingSmsSender recorder = new RecordingSmsSender();
        BackgroundSmsSender sms = new BackgroundSmsSender(recorder, executor, meters);
        TransactionSynchronizationManager.initSynchronization();

        sms.sendAfterCommit(MESSAGE);
        assertThat(recorder.countAfterAWhile(NUMBER)).isZero();
        TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);

        recorder.firstCode(NUMBER);
        assertThat(count("sent")).isOne();
    }

    @Test
    void sendAfterCommitWhenRolledBackShouldSendNothing() {
        RecordingSmsSender recorder = new RecordingSmsSender();
        BackgroundSmsSender sms = new BackgroundSmsSender(recorder, executor, meters);
        TransactionSynchronizationManager.initSynchronization();

        sms.sendAfterCommit(MESSAGE);
        TransactionSynchronizationManager.getSynchronizations()
                .forEach(sync -> sync.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));

        assertThat(recorder.countAfterAWhile(NUMBER)).isZero();
    }

    @Test
    void sendAfterCommitShouldCountRefusedAndFailedApart() throws Exception {
        CountDownLatch done = new CountDownLatch(2);
        BackgroundSmsSender sms = new BackgroundSmsSender(message -> {
            done.countDown();
            throw message.body().startsWith("refuse") ? new SmsRejectedException("refused")
                    : new IllegalStateException("Twilio is down");
        }, executor, meters);

        sms.sendAfterCommit(new SmsMessage(NUMBER, "refuse this"));
        sms.sendAfterCommit(new SmsMessage(NUMBER, "fail this"));

        assertThat(done.await(5, TimeUnit.SECONDS)).isTrue();
        executor.shutdown();
        executor.getThreadPoolExecutor().awaitTermination(5, TimeUnit.SECONDS);
        assertThat(count("rejected")).isOne();
        assertThat(count("failed")).isOne();
    }

    @Test
    void sendAfterCommitWhenQueueIsFullShouldDropAndCount() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch started = new CountDownLatch(1);
        BackgroundSmsSender sms = new BackgroundSmsSender(message -> {
            started.countDown();
            try {
                release.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }, executor, meters);

        sms.sendAfterCommit(MESSAGE);
        assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
        sms.sendAfterCommit(MESSAGE);
        sms.sendAfterCommit(MESSAGE);
        release.countDown();

        assertThat(count("dropped")).isOne();
    }

    private double count(String outcome) {
        return meters.get("notification.sms.sent").tag("outcome", outcome).counter().count();
    }

    private static ThreadPoolTaskExecutor executor(int threads, int queueSize) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(threads);
        executor.setMaxPoolSize(threads);
        executor.setQueueCapacity(queueSize);
        executor.initialize();
        return executor;
    }
}
