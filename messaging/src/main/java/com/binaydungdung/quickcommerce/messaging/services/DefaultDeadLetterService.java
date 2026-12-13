package com.binaydungdung.quickcommerce.messaging.services;

import com.binaydungdung.quickcommerce.messaging.api.DeadLetterDetails;
import com.binaydungdung.quickcommerce.messaging.api.DeadLetterPage;
import com.binaydungdung.quickcommerce.messaging.api.DeadLetterService;
import com.binaydungdung.quickcommerce.messaging.api.EventHeaders;
import com.binaydungdung.quickcommerce.messaging.api.ReplayFailure;
import com.binaydungdung.quickcommerce.messaging.models.DeadLetter;
import com.binaydungdung.quickcommerce.messaging.repositories.DeadLetterRepository;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.Header;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Slice;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.KafkaHeaders;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * The dead-letter topic's message keeps the original key, value and headers, and Spring adds where it was first read
 * (kafka_original-topic, -partition, -offset) and why it failed (kafka_exception-message, -cause-fqcn), which is what
 * is stored. Counter messaging.dead.letters, tagged with the consumer, counts the messages kept; an alert on it tells
 * a person to look.
 */
public class DefaultDeadLetterService implements DeadLetterService {

    private static final Logger log = LoggerFactory.getLogger(DefaultDeadLetterService.class);
    private static final List<String> EVENT_HEADERS = List.of(EventHeaders.EVENT_ID, EventHeaders.EVENT_TYPE,
            EventHeaders.OCCURRED_AT, EventHeaders.CORRELATION_ID, EventHeaders.CAUSATION_ID);

    private final DeadLetterRepository deadLetters;
    private final KafkaTemplate<String, String> kafka;
    private final Duration sendTimeout;
    private final MeterRegistry meters;
    private final Clock clock;

    public DefaultDeadLetterService(DeadLetterRepository deadLetters, KafkaTemplate<String, String> kafka,
                                    Duration sendTimeout, MeterRegistry meters, Clock clock) {
        this.deadLetters = deadLetters;
        this.kafka = kafka;
        this.sendTimeout = sendTimeout;
        this.meters = meters;
        this.clock = clock;
    }

    @Override
    public void record(String consumer, ConsumerRecord<String, String> record) {
        String topic = text(record, KafkaHeaders.ORIGINAL_TOPIC).orElse(record.topic());
        int partition = number(record, KafkaHeaders.ORIGINAL_PARTITION).map(Long::intValue)
                .orElse(record.partition());
        long offset = number(record, KafkaHeaders.ORIGINAL_OFFSET).orElse(record.offset());
        UUID eventId = EventHeaders.read(record.headers(), EventHeaders.EVENT_ID).flatMap(DefaultDeadLetterService::uuid)
                .orElse(null);
        String eventType = EventHeaders.read(record.headers(), EventHeaders.EVENT_TYPE).orElse(null);
        String why = error(record);
        why = why.length() > DeadLetter.MAX_ERROR_LENGTH ? why.substring(0, DeadLetter.MAX_ERROR_LENGTH) : why;
        int kept = deadLetters.insertIfAbsent(UUID.randomUUID(), consumer, topic, partition, offset, record.key(),
                eventId, eventType, record.value() == null ? "" : record.value(), why, clock.instant());
        if (kept == 1) {
            Counter.builder("messaging.dead.letters").description("Messages a consumer gave up on after its retries")
                    .tag("consumer", consumer).register(meters).increment();
            log.error("{} gave up on {} at {}-{}@{} eventId={} after its retries: {}", consumer, eventType, topic,
                    partition, offset, eventId, why);
        }
    }

    @Override
    public DeadLetterPage listWaiting(int page, int size) {
        Slice<DeadLetter> slice = deadLetters.findByReplayedAtIsNullOrderByFailedAtDescIdAsc(PageRequest.of(page, size));
        return new DeadLetterPage(slice.map(DefaultDeadLetterService::details).getContent(), page, size,
                slice.hasNext());
    }

    @Override
    public Optional<DeadLetterDetails> find(UUID deadLetterId) {
        return deadLetters.findById(deadLetterId).map(DefaultDeadLetterService::details);
    }

    @Override
    public Result<DeadLetterDetails, ReplayFailure> replay(UUID deadLetterId, UUID replayedBy) {
        DeadLetter deadLetter = deadLetters.findById(deadLetterId).orElse(null);
        if (deadLetter == null) {
            return Result.failure(new ReplayFailure.NotFound(deadLetterId));
        }
        Instant now = clock.instant();
        if (deadLetters.markReplayed(deadLetterId, replayedBy, now) == 0) {
            DeadLetter replayed = deadLetters.findById(deadLetterId).orElseThrow();
            return Result.failure(new ReplayFailure.AlreadyReplayed(deadLetterId, replayed.getReplayedAt()));
        }
        try {
            kafka.send(replayRecord(deadLetter)).get(sendTimeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (ExecutionException | TimeoutException | RuntimeException e) {
            deadLetters.undoReplay(deadLetterId, now);
            log.warn("could not send dead letter {} again to {}: {}", deadLetterId, deadLetter.getTopic(),
                    e.getCause() == null ? e : e.getCause());
            return Result.failure(new ReplayFailure.KafkaUnavailable(deadLetterId));
        } catch (InterruptedException e) {
            deadLetters.undoReplay(deadLetterId, now);
            Thread.currentThread().interrupt();
            return Result.failure(new ReplayFailure.KafkaUnavailable(deadLetterId));
        }
        log.info("dead letter {} of {} sent again to {} by {}", deadLetterId, deadLetter.getConsumer(),
                deadLetter.getTopic(), replayedBy);
        return Result.success(details(deadLetters.findById(deadLetterId).orElseThrow()));
    }

    /** Only the event headers go with it; the retry and dead-letter headers of the first round would confuse the next. */
    private static ProducerRecord<String, String> replayRecord(DeadLetter deadLetter) {
        ProducerRecord<String, String> record =
                new ProducerRecord<>(deadLetter.getTopic(), deadLetter.getMessageKey(), deadLetter.getPayload());
        if (deadLetter.getEventId() != null) {
            record.headers().add(header(EventHeaders.EVENT_ID, deadLetter.getEventId().toString()));
        }
        if (deadLetter.getEventType() != null) {
            record.headers().add(header(EventHeaders.EVENT_TYPE, deadLetter.getEventType()));
        }
        return record;
    }

    private static Header header(String name, String value) {
        return new RecordHeader(name, value.getBytes(StandardCharsets.UTF_8));
    }

    private static DeadLetterDetails details(DeadLetter deadLetter) {
        return new DeadLetterDetails(deadLetter.getId(), deadLetter.getConsumer(), deadLetter.getTopic(),
                deadLetter.getPartition(), deadLetter.getOffset(), deadLetter.getMessageKey(),
                deadLetter.getEventId(), deadLetter.getEventType(), deadLetter.getPayload(), deadLetter.getError(),
                deadLetter.getFailedAt(), deadLetter.getReplayedAt(), deadLetter.getReplayedBy());
    }

    /** The exception's message, and the class of its cause when it has one, since the message is often Spring's. */
    private static String error(ConsumerRecord<String, String> record) {
        String message = text(record, KafkaHeaders.EXCEPTION_MESSAGE).filter(text -> !text.isBlank())
                .orElse("unknown");
        return text(record, KafkaHeaders.EXCEPTION_CAUSE_FQCN).map(cause -> message + " (cause: " + cause + ")")
                .orElse(message);
    }

    private static Optional<String> text(ConsumerRecord<String, String> record, String name) {
        return EventHeaders.read(record.headers(), name);
    }

    /** Spring writes the original partition as 4 bytes and the offset as 8. */
    private static Optional<Long> number(ConsumerRecord<String, String> record, String name) {
        Header header = record.headers().lastHeader(name);
        if (header == null || header.value() == null) {
            return Optional.empty();
        }
        ByteBuffer bytes = ByteBuffer.wrap(header.value());
        return switch (header.value().length) {
            case Integer.BYTES -> Optional.of((long) bytes.getInt());
            case Long.BYTES -> Optional.of(bytes.getLong());
            default -> Optional.empty();
        };
    }

    private static Optional<UUID> uuid(String text) {
        try {
            return Optional.of(UUID.fromString(text));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}
