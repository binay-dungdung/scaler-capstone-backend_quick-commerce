package com.binaydungdung.quickcommerce.notification.email.services;

import com.binaydungdung.quickcommerce.notification.email.repositories.OutboxEmailRepository;
import com.binaydungdung.quickcommerce.notification.email.repositories.OutboxEmailRepository.WaitingEmails;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.TimeGauge;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.TimeUnit;

/**
 * Two gauges on the emails not sent yet: notification.email.outbox.waiting, how many there are, and
 * notification.email.outbox.waiting.oldest.age, how long ago the oldest of them was queued. The age is the one alert that
 * catches every way the outbox can get stuck: the provider down, senders that stopped running, or emails going round
 * in retries. Emails the outbox gave up on are not counted; the given.up counter covers those.
 * <p>
 * Every instance reads the numbers from the database every backlogCheckInterval, so reading the metrics never waits on
 * the database. The age is worked out when it is read, from the oldest email last seen, so between checks it keeps
 * growing as it really does. Until the first check both gauges are NaN (not known yet). If a check fails, the last
 * numbers are kept, so an alert on the age does not stop firing while the database is down.
 */
public class EmailOutboxBacklog {

    private static final Logger log = LoggerFactory.getLogger(EmailOutboxBacklog.class);

    private final OutboxEmailRepository outbox;
    private final Clock clock;

    private volatile Snapshot last;

    public EmailOutboxBacklog(OutboxEmailRepository outbox, MeterRegistry meters, Clock clock) {
        this.outbox = outbox;
        this.clock = clock;
        Gauge.builder("notification.email.outbox.waiting", this, EmailOutboxBacklog::waiting)
                .description("Emails not sent yet and not given up on")
                .register(meters);
        TimeGauge.builder("notification.email.outbox.waiting.oldest.age", this, TimeUnit.SECONDS,
                        EmailOutboxBacklog::oldestAgeSeconds)
                .description("How long ago the oldest email not sent yet was queued, 0 when there is none")
                .register(meters);
    }

    @Scheduled(fixedDelayString = "${notification.email.outbox.backlog-check-interval:PT30S}",
            initialDelayString = "${notification.email.outbox.backlog-check-interval:PT30S}")
    public void runOnSchedule() {
        check();
    }

    /** Reads how many emails are waiting and when the oldest was queued. */
    public void check() {
        try {
            WaitingEmails waiting = outbox.findWaiting();
            last = new Snapshot(waiting.getTotal(), waiting.getOldestCreatedAt());
        } catch (DataAccessException e) {
            log.warn("email outbox backlog check failed, the gauges keep the last numbers", e);
        }
    }

    double waiting() {
        Snapshot snapshot = last;
        return snapshot == null ? Double.NaN : snapshot.total();
    }

    double oldestAgeSeconds() {
        Snapshot snapshot = last;
        if (snapshot == null) {
            return Double.NaN;
        }
        if (snapshot.oldestCreatedAt() == null) {
            return 0;
        }
        Duration age = Duration.between(snapshot.oldestCreatedAt(), clock.instant());
        return age.isNegative() ? 0 : age.toMillis() / 1000.0;
    }

    private record Snapshot(long total, Instant oldestCreatedAt) {
    }
}