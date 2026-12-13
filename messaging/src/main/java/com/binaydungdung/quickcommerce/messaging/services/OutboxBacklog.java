package com.binaydungdung.quickcommerce.messaging.services;

import com.binaydungdung.quickcommerce.messaging.repositories.OutboxEventRepository;
import com.binaydungdung.quickcommerce.messaging.repositories.OutboxEventRepository.WaitingEvents;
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
 * Two gauges on the events not sent to Kafka yet: messaging.outbox.waiting, how many there are, and
 * messaging.outbox.waiting.oldest.age, how long ago the oldest of them was written. The age catches every way the
 * relay can get stuck: Kafka down, no instance holding the lease, or an event that keeps failing. Works like the
 * email outbox's backlog: every instance reads the numbers every backlogCheckInterval, both gauges are NaN until the
 * first check, and a failed check keeps the last numbers.
 */
public class OutboxBacklog {

    private static final Logger log = LoggerFactory.getLogger(OutboxBacklog.class);

    private final OutboxEventRepository outbox;
    private final Clock clock;

    private volatile Snapshot last;

    public OutboxBacklog(OutboxEventRepository outbox, MeterRegistry meters, Clock clock) {
        this.outbox = outbox;
        this.clock = clock;
        Gauge.builder("messaging.outbox.waiting", this, OutboxBacklog::waiting)
                .description("Events not sent to Kafka yet and not given up on")
                .register(meters);
        TimeGauge.builder("messaging.outbox.waiting.oldest.age", this, TimeUnit.SECONDS,
                        OutboxBacklog::oldestAgeSeconds)
                .description("How long ago the oldest event not sent yet was written, 0 when there is none")
                .register(meters);
    }

    @Scheduled(fixedDelayString = "${messaging.outbox.backlog-check-interval:PT30S}",
            initialDelayString = "${messaging.outbox.backlog-check-interval:PT30S}")
    public void runOnSchedule() {
        check();
    }

    /** Reads how many events are waiting and when the oldest was written. */
    public void check() {
        try {
            WaitingEvents waiting = outbox.findWaitingSummary();
            last = new Snapshot(waiting.getTotal(), waiting.getOldestCreatedAt());
        } catch (DataAccessException e) {
            log.warn("event outbox backlog check failed, the gauges keep the last numbers", e);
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