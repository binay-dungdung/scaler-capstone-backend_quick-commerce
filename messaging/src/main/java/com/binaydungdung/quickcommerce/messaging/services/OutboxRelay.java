package com.binaydungdung.quickcommerce.messaging.services;

import com.binaydungdung.quickcommerce.messaging.api.EventHeaders;
import com.binaydungdung.quickcommerce.messaging.api.JobLease;
import com.binaydungdung.quickcommerce.messaging.configs.MessagingProperties;
import com.binaydungdung.quickcommerce.messaging.models.OutboxEvent;
import com.binaydungdung.quickcommerce.messaging.repositories.OutboxEventRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.errors.InvalidTopicException;
import org.apache.kafka.common.errors.RecordTooLargeException;
import org.apache.kafka.common.errors.SerializationException;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.scheduling.annotation.Scheduled;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Sends the events in the outbox to Kafka. Every instance runs it on a schedule, but only the one holding the
 * outbox-relay lease sends, so events go out in the order they were written: per key, which is all Kafka keeps anyway,
 * the events of one order reach its partition in order. A batch is handed to the producer at once and then waited on
 * in order; the events Kafka took are marked sent in one statement.
 * <p>
 * Delivery is at least once. If the instance stops after Kafka took a batch but before marking it, the next holder
 * sends it again, so consumers skip events they already handled. When Kafka does not take an event, the relay marks
 * what was taken before it, leaves that event and the ones after it waiting, and pauses for pauseAfterFailure; the
 * ones after it may have reached Kafka and are sent again. An event Kafka will never take (too large, bad topic) is
 * given up on, so it does not hold up the rest.
 * <p>
 * Each event is sent in the trace of the request or job that wrote it (see {@link OutboxTracing}), so its consumers
 * log the same trace id.
 * <p>
 * Counters: messaging.outbox.published, messaging.outbox.send.failures (Kafka did not take an event, it will be sent
 * again), messaging.outbox.given.up and messaging.outbox.pauses.
 */
public class OutboxRelay {

    public static final String LEASE = "outbox-relay";

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);

    private final OutboxEventRepository outbox;
    private final JobLease lease;
    private final KafkaTemplate<String, String> kafka;
    private final OutboxTracing tracing;
    private final MessagingProperties.Outbox properties;
    private final Clock clock;
    private final String holder = "relay-" + UUID.randomUUID();
    private final Counter publishedCounter;
    private final Counter failureCounter;
    private final Counter givenUpCounter;
    private final Counter pauseCounter;

    private volatile Instant pausedUntil = Instant.MIN;

    public OutboxRelay(OutboxEventRepository outbox, JobLease lease, KafkaTemplate<String, String> kafka,
                       OutboxTracing tracing, MessagingProperties.Outbox properties, MeterRegistry meters,
                       Clock clock) {
        this.outbox = outbox;
        this.lease = lease;
        this.kafka = kafka;
        this.tracing = tracing;
        this.properties = properties;
        this.clock = clock;
        this.publishedCounter = Counter.builder("messaging.outbox.published")
                .description("Events Kafka took from the outbox").register(meters);
        this.failureCounter = Counter.builder("messaging.outbox.send.failures")
                .description("Events Kafka did not take that will be sent again").register(meters);
        this.givenUpCounter = Counter.builder("messaging.outbox.given.up")
                .description("Events Kafka will never take, such as too large ones").register(meters);
        this.pauseCounter = Counter.builder("messaging.outbox.pauses")
                .description("Times the relay stopped because Kafka did not take an event").register(meters);
    }

    @Scheduled(fixedDelayString = "${messaging.outbox.interval:PT0.5S}",
            initialDelayString = "${messaging.outbox.interval:PT0.5S}")
    public void runOnSchedule() {
        relay();
    }

    /** Sends every waiting event if this instance holds the lease, and returns how many Kafka took. */
    public int relay() {
        if (clock.instant().isBefore(pausedUntil)) {
            return 0;
        }
        int published = 0;
        while (lease.tryHold(LEASE, holder, properties.leaseFor())) {
            List<OutboxEvent> batch = outbox.findWaiting(properties.batchSize());
            if (batch.isEmpty()) {
                break;
            }
            Batch sent = send(batch);
            published += sent.published();
            if (sent.stopped()) {
                pause();
                break;
            }
            if (batch.size() < properties.batchSize()) {
                break;
            }
        }
        return published;
    }

    /** Lets another instance take over at once when this one shuts down. */
    public void stop() {
        lease.release(LEASE, holder);
    }

    private Batch send(List<OutboxEvent> batch) {
        List<CompletableFuture<SendResult<String, String>>> futures = new ArrayList<>(batch.size());
        for (OutboxEvent event : batch) {
            try {
                futures.add(tracing.inTrace(event.getTraceParent(), () -> kafka.send(record(event))));
            } catch (RuntimeException e) {
                futures.add(CompletableFuture.failedFuture(e));
            }
        }
        long deadline = System.nanoTime() + properties.sendTimeout().toNanos();
        List<UUID> taken = new ArrayList<>(batch.size());
        boolean stopped = false;
        for (int i = 0; i < batch.size(); i++) {
            OutboxEvent event = batch.get(i);
            Throwable failure = waitFor(futures.get(i), deadline);
            if (failure == null) {
                taken.add(event.getId());
            } else if (isPermanent(failure)) {
                giveUp(event, failure);
            } else {
                outbox.recordFailedAttempt(event.getId(), describe(failure));
                failureCounter.increment();
                log.warn("outbox relay could not send event id={} type={} topic={} error=\"{}\"", event.getId(),
                        event.getEventType(), event.getTopic(), describe(failure));
                stopped = true;
                break;
            }
        }
        if (!taken.isEmpty()) {
            outbox.markPublished(taken, clock.instant());
            publishedCounter.increment(taken.size());
        }
        return new Batch(taken.size(), stopped);
    }

    private static ProducerRecord<String, String> record(OutboxEvent event) {
        ProducerRecord<String, String> record =
                new ProducerRecord<>(event.getTopic(), event.getMessageKey(), event.getPayload());
        header(record, EventHeaders.EVENT_ID, event.getId().toString());
        header(record, EventHeaders.EVENT_TYPE, event.getEventType());
        header(record, EventHeaders.OCCURRED_AT, event.getOccurredAt().toString());
        header(record, EventHeaders.CORRELATION_ID, event.getCorrelationId().toString());
        if (event.getCausationId() != null) {
            header(record, EventHeaders.CAUSATION_ID, event.getCausationId().toString());
        }
        return record;
    }

    private static void header(ProducerRecord<String, String> record, String name, String value) {
        record.headers().add(new RecordHeader(name, value.getBytes(StandardCharsets.UTF_8)));
    }

    /** Null when Kafka took the event before the deadline, otherwise why it did not. */
    private static Throwable waitFor(CompletableFuture<SendResult<String, String>> future, long deadline) {
        try {
            future.get(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
            return null;
        } catch (ExecutionException e) {
            return e.getCause() == null ? e : e.getCause();
        } catch (TimeoutException e) {
            return e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return e;
        }
    }

    private static boolean isPermanent(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof RecordTooLargeException || cause instanceof InvalidTopicException
                    || cause instanceof SerializationException) {
                return true;
            }
        }
        return false;
    }

    private void giveUp(OutboxEvent event, Throwable failure) {
        outbox.markFailed(event.getId(), clock.instant(), describe(failure));
        givenUpCounter.increment();
        log.error("outbox relay gave up on event id={} type={} topic={} because Kafka will never take it",
                event.getId(), event.getEventType(), event.getTopic(), failure);
    }

    private void pause() {
        pausedUntil = clock.instant().plus(properties.pauseAfterFailure());
        pauseCounter.increment();
        log.warn("outbox relay paused until {} because Kafka did not take an event", pausedUntil);
    }

    /** Names the deepest cause, since Kafka's own exception is usually a "Send failed" around the real reason. */
    private static String describe(Throwable failure) {
        Throwable e = failure;
        while (e.getCause() != null && e.getCause() != e) {
            e = e.getCause();
        }
        String error = e.getMessage() == null
                ? e.getClass().getSimpleName()
                : e.getClass().getSimpleName() + ": " + e.getMessage();
        return error.length() > OutboxEvent.MAX_ERROR_LENGTH ? error.substring(0, OutboxEvent.MAX_ERROR_LENGTH) : error;
    }

    private record Batch(int published, boolean stopped) {
    }
}
