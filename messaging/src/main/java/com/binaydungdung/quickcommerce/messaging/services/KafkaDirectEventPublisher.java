package com.binaydungdung.quickcommerce.messaging.services;

import com.binaydungdung.quickcommerce.messaging.api.DirectEventPublisher;
import com.binaydungdung.quickcommerce.messaging.api.EventHeaders;
import com.binaydungdung.quickcommerce.shared.domain.events.DomainEvent;
import io.micrometer.core.instrument.MeterRegistry;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Sends the event with the same headers as the outbox relay, and waits up to sendTimeout. Counters:
 * messaging.direct.published and messaging.direct.failures, both tagged with the topic.
 */
public class KafkaDirectEventPublisher implements DirectEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(KafkaDirectEventPublisher.class);

    private final KafkaTemplate<String, String> kafka;
    private final EventJson json;
    private final Duration sendTimeout;
    private final MeterRegistry meters;

    public KafkaDirectEventPublisher(KafkaTemplate<String, String> kafka, EventJson json, Duration sendTimeout,
                                     MeterRegistry meters) {
        this.kafka = kafka;
        this.json = json;
        this.sendTimeout = sendTimeout;
        this.meters = meters;
    }

    @Override
    public boolean publish(DomainEvent event) {
        ProducerRecord<String, String> record = new ProducerRecord<>(event.topic(), event.key(), json.write(event));
        header(record, EventHeaders.EVENT_ID, event.eventId().toString());
        header(record, EventHeaders.EVENT_TYPE, event.getClass().getSimpleName());
        header(record, EventHeaders.OCCURRED_AT, event.occurredAt().toString());
        header(record, EventHeaders.CORRELATION_ID, event.correlationId().toString());
        event.causationId().ifPresent(id -> header(record, EventHeaders.CAUSATION_ID, id.toString()));
        try {
            kafka.send(record).get(sendTimeout.toMillis(), TimeUnit.MILLISECONDS);
            meters.counter("messaging.direct.published", "topic", event.topic()).increment();
            return true;
        } catch (ExecutionException | TimeoutException | RuntimeException e) {
            meters.counter("messaging.direct.failures", "topic", event.topic()).increment();
            log.warn("direct publish to {} failed type={} error=\"{}\"", event.topic(),
                    event.getClass().getSimpleName(), e.getCause() == null ? e : e.getCause());
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private static void header(ProducerRecord<String, String> record, String name, String value) {
        record.headers().add(new RecordHeader(name, value.getBytes(StandardCharsets.UTF_8)));
    }
}
