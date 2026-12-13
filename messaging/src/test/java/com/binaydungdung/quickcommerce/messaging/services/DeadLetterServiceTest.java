package com.binaydungdung.quickcommerce.messaging.services;

import com.binaydungdung.quickcommerce.messaging.MessagingTestSupport;
import com.binaydungdung.quickcommerce.messaging.api.DeadLetterDetails;
import com.binaydungdung.quickcommerce.messaging.api.DeadLetterService;
import com.binaydungdung.quickcommerce.messaging.api.EventHeaders;
import com.binaydungdung.quickcommerce.messaging.api.ReplayFailure;
import com.binaydungdung.quickcommerce.messaging.repositories.DeadLetterRepository;
import com.binaydungdung.quickcommerce.messaging.testing.TestTopics;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import com.binaydungdung.quickcommerce.shared.testing.MovableClock;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.apache.kafka.common.header.internals.RecordHeaders;
import org.apache.kafka.common.record.TimestampType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Dead letters against real Postgres and Kafka. A message is built the way Spring Kafka hands it to a dead-letter
 * handler: read from the dead-letter topic, with headers saying where it was first read and why it failed.
 */
@SpringBootTest
class DeadLetterServiceTest {

    private static final UUID ADMIN = UUID.fromString("4c2f8d61-0b6e-4a8e-9a57-2f0d3c8b1e01");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        MessagingTestSupport.register(registry);
    }

    @Autowired
    private DeadLetterService deadLetters;
    @Autowired
    private DeadLetterRepository repository;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private MovableClock clock;

    private final String topic = MessagingTestSupport.newTopic();
    private final UUID eventId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        clock.moveTo(Instant.parse("2026-12-12T10:00:00Z"));
        jdbc.update("DELETE FROM messaging.dead_letters");
    }

    @Test
    void recordShouldKeepMessageOnceWithWhereItWasReadAndWhy() {
        deadLetters.record("order-emails", fromDeadLetterTopic(7, 1042));
        deadLetters.record("order-emails", fromDeadLetterTopic(7, 1042));

        assertThat(deadLetters.listWaiting(0, 20).deadLetters()).singleElement().satisfies(deadLetter -> {
            assertThat(deadLetter.consumer()).isEqualTo("order-emails");
            assertThat(deadLetter.topic()).isEqualTo(topic);
            assertThat(deadLetter.partition()).isEqualTo(7);
            assertThat(deadLetter.offset()).isEqualTo(1042);
            assertThat(deadLetter.key()).isEqualTo("order-1");
            assertThat(deadLetter.eventId()).isEqualTo(eventId);
            assertThat(deadLetter.eventType()).isEqualTo("OrderStatusChanged");
            assertThat(deadLetter.payload()).isEqualTo("{\"orderId\": \"order-1\"}");
            assertThat(deadLetter.error()).isEqualTo(
                    "Listener failed (cause: org.springframework.dao.DataAccessResourceFailureException)");
            assertThat(deadLetter.failedAt()).isEqualTo(clock.instant());
            assertThat(deadLetter.replayedAt()).isNull();
        });
    }

    @Test
    void recordWhenSameMessageReachesAnotherConsumerShouldKeepBoth() {
        deadLetters.record("order-emails", fromDeadLetterTopic(0, 5));
        deadLetters.record("audit-log", fromDeadLetterTopic(0, 5));

        assertThat(deadLetters.listWaiting(0, 20).deadLetters()).extracting(DeadLetterDetails::consumer)
                .containsExactlyInAnyOrder("order-emails", "audit-log");
    }

    @Test
    void listWaitingShouldShowNewestFirstInPages() {
        deadLetters.record("order-emails", fromDeadLetterTopic(0, 1));
        clock.moveBy(Duration.ofMinutes(1));
        deadLetters.record("order-emails", fromDeadLetterTopic(0, 2));
        clock.moveBy(Duration.ofMinutes(1));
        deadLetters.record("order-emails", fromDeadLetterTopic(0, 3));

        assertThat(deadLetters.listWaiting(0, 2).deadLetters()).extracting(DeadLetterDetails::offset)
                .containsExactly(3L, 2L);
        assertThat(deadLetters.listWaiting(0, 2).hasMore()).isTrue();
        assertThat(deadLetters.listWaiting(1, 2).deadLetters()).extracting(DeadLetterDetails::offset)
                .containsExactly(1L);
        assertThat(deadLetters.listWaiting(1, 2).hasMore()).isFalse();
    }

    @Test
    void replayShouldSendMessageAgainToTopicItWasReadFromOnce() {
        deadLetters.record("order-emails", fromDeadLetterTopic(0, 9));
        UUID id = deadLetters.listWaiting(0, 20).deadLetters().get(0).id();
        clock.moveBy(Duration.ofHours(1));

        Result<DeadLetterDetails, ReplayFailure> replayed = deadLetters.replay(id, ADMIN);

        DeadLetterDetails details = replayed.fold(success -> success, failure -> null);
        assertThat(details.replayedAt()).isEqualTo(clock.instant());
        assertThat(details.replayedBy()).isEqualTo(ADMIN);
        List<ConsumerRecord<String, String>> sent = TestTopics.read(topic, any -> true);
        assertThat(sent).singleElement().satisfies(record -> {
            assertThat(record.key()).isEqualTo("order-1");
            assertThat(record.value()).isEqualTo("{\"orderId\": \"order-1\"}");
            assertThat(EventHeaders.read(record.headers(), EventHeaders.EVENT_ID)).contains(eventId.toString());
            assertThat(EventHeaders.read(record.headers(), EventHeaders.EVENT_TYPE)).contains("OrderStatusChanged");
            assertThat(record.headers().lastHeader(KafkaHeaders.ORIGINAL_TOPIC)).isNull();
        });
        assertThat(deadLetters.listWaiting(0, 20).deadLetters()).isEmpty();
        assertThat(failure(deadLetters.replay(id, ADMIN)))
                .isEqualTo(new ReplayFailure.AlreadyReplayed(id, clock.instant()));
    }

    @Test
    void replayWhenNoSuchMessageShouldFail() {
        UUID id = UUID.randomUUID();

        assertThat(failure(deadLetters.replay(id, ADMIN)))
                .isEqualTo(new ReplayFailure.NotFound(id));
        assertThat(deadLetters.find(id)).isEmpty();
    }

    @Test
    void replayWhenKafkaIsDownShouldFailAndLetItBeSentLater() {
        deadLetters.record("order-emails", fromDeadLetterTopic(0, 11));
        UUID id = deadLetters.listWaiting(0, 20).deadLetters().get(0).id();
        KafkaTemplate<String, String> down = MessagingTestSupport.kafkaThatIsDown();
        DeadLetterService withKafkaDown = new DefaultDeadLetterService(repository, down, Duration.ofSeconds(1),
                new SimpleMeterRegistry(), clock);

        assertThat(failure(withKafkaDown.replay(id, ADMIN)))
                .isEqualTo(new ReplayFailure.KafkaUnavailable(id));

        assertThat(deadLetters.find(id)).map(DeadLetterDetails::replayedAt).isEqualTo(Optional.empty());
        assertThat(deadLetters.replay(id, ADMIN).isSuccess()).isTrue();
        down.getProducerFactory().reset();
    }

    private static ReplayFailure failure(Result<DeadLetterDetails, ReplayFailure> result) {
        return result.fold(success -> null, failure -> failure);
    }

    /** A message as the dead-letter topic holds it after the consumer gave up on it at partition and offset. */
    private ConsumerRecord<String, String> fromDeadLetterTopic(int partition, long offset) {
        RecordHeaders headers = new RecordHeaders();
        headers.add(text(EventHeaders.EVENT_ID, eventId.toString()));
        headers.add(text(EventHeaders.EVENT_TYPE, "OrderStatusChanged"));
        headers.add(text(KafkaHeaders.ORIGINAL_TOPIC, topic));
        headers.add(new RecordHeader(KafkaHeaders.ORIGINAL_PARTITION,
                ByteBuffer.allocate(Integer.BYTES).putInt(partition).array()));
        headers.add(new RecordHeader(KafkaHeaders.ORIGINAL_OFFSET,
                ByteBuffer.allocate(Long.BYTES).putLong(offset).array()));
        headers.add(text(KafkaHeaders.EXCEPTION_MESSAGE, "Listener failed"));
        headers.add(text(KafkaHeaders.EXCEPTION_CAUSE_FQCN,
                "org.springframework.dao.DataAccessResourceFailureException"));
        return new ConsumerRecord<>(topic + "-order-emails-dlt", 0, 3, 0L, TimestampType.CREATE_TIME, 0, 0,
                "order-1", "{\"orderId\": \"order-1\"}", headers, Optional.empty());
    }

    private static RecordHeader text(String name, String value) {
        return new RecordHeader(name, value.getBytes(StandardCharsets.UTF_8));
    }
}
