package com.binaydungdung.quickcommerce.messaging.services;

import com.binaydungdung.quickcommerce.messaging.MessagingTestSupport;
import com.binaydungdung.quickcommerce.messaging.TestEvent;
import com.binaydungdung.quickcommerce.messaging.api.EventHeaders;
import com.binaydungdung.quickcommerce.messaging.api.JobLease;
import com.binaydungdung.quickcommerce.messaging.configs.MessagingProperties;
import com.binaydungdung.quickcommerce.messaging.repositories.OutboxEventRepository;
import com.binaydungdung.quickcommerce.messaging.testing.TestTopics;
import com.binaydungdung.quickcommerce.shared.domain.events.DomainEventPublisher;
import com.binaydungdung.quickcommerce.shared.testing.MovableClock;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micrometer.observation.ObservationRegistry;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The outbox publisher and the relay against real Postgres and Kafka. Each test starts with an empty outbox and a free
 * relay lease, and builds its relays itself, so it can give them their own Kafka, timeouts and lease holder. The
 * payload is stored as JSONB, which keeps the values but not the key order or spacing, so tests read the JSON.
 */
@SpringBootTest
class OutboxRelayTest {

    private static final MessagingProperties.Outbox PROPERTIES = new MessagingProperties.Outbox(null, 3,
            Duration.ofSeconds(5), Duration.ofSeconds(30), Duration.ofSeconds(5), null, null);

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        MessagingTestSupport.register(registry);
    }

    @Autowired
    private DomainEventPublisher publisher;
    @Autowired
    private OutboxEventRepository outbox;
    @Autowired
    private KafkaTemplate<String, String> kafka;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private MovableClock clock;
    @Autowired
    private PlatformTransactionManager transactionManager;

    private final String topic = MessagingTestSupport.newTopic();

    @BeforeEach
    void setUp() {
        clock.moveTo(Instant.parse("2026-12-12T10:00:00Z"));
        jdbc.update("DELETE FROM messaging.outbox_events");
        jdbc.update("UPDATE messaging.job_leases SET holder = NULL, held_until = '-infinity'");
    }

    @Test
    void relayShouldSendCommittedEventWithKeyHeadersAndJson() throws Exception {
        TestEvent event = TestEvent.of(topic, "order-1", "packed", clock.instant());
        publishInTransaction(event);

        assertThat(relay(kafka).relay()).isOne();

        ConsumerRecord<String, String> record = TestTopics.read(topic, any -> true).get(0);
        assertThat(record.key()).isEqualTo("order-1");
        assertThat(header(record, EventHeaders.EVENT_ID)).isEqualTo(event.eventId().toString());
        assertThat(header(record, EventHeaders.EVENT_TYPE)).isEqualTo("TestEvent");
        assertThat(header(record, EventHeaders.OCCURRED_AT)).isEqualTo("2026-12-12T10:00:00Z");
        assertThat(header(record, EventHeaders.CORRELATION_ID)).isEqualTo(event.correlationId().toString());
        assertThat(record.headers().lastHeader(EventHeaders.CAUSATION_ID)).isNull();
        JsonNode json = new ObjectMapper().readTree(record.value());
        assertThat(json.get("note").asText()).isEqualTo("packed");
        assertThat(json.get("occurredAt").asText()).isEqualTo("2026-12-12T10:00:00Z");
        assertThat(json.get("order").asText()).isEqualTo("9d8c7b6a-5f4e-4d3c-8b2a-1f0e9d8c7b6a");
        assertThat(json.get("causationId").isNull()).isTrue();
        assertThat(row(event.eventId())).containsEntry("attempts", 1).containsEntry("last_error", null);
        assertThat(row(event.eventId()).get("published_at")).isNotNull();
        assertThat(relay(kafka).relay()).isZero();
    }

    @Test
    void publishWhenTransactionRollsBackShouldWriteNothing() {
        TestEvent event = TestEvent.of(topic, "order-1", "packed", clock.instant());

        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            publisher.publish(event);
            status.setRollbackOnly();
        });

        assertThat(jdbc.queryForObject("SELECT count(*) FROM messaging.outbox_events", Integer.class)).isZero();
    }

    @Test
    void publishWhenNoTransactionShouldThrowException() {
        assertThatThrownBy(() -> publisher.publish(TestEvent.of(topic, "order-1", "packed", clock.instant())))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    @Test
    void relayShouldSendEventsOfOneKeyInTheOrderTheyWereWritten() {
        List<String> notes = List.of("placed", "confirmed", "picking", "packed", "out for delivery", "delivered", "x");
        notes.forEach(note -> publishInTransaction(TestEvent.of(topic, "order-1", note, clock.instant())));

        assertThat(relay(kafka).relay()).isEqualTo(notes.size());

        List<ConsumerRecord<String, String>> read = readAtLeast(notes.size());
        assertThat(read).extracting(OutboxRelayTest::note).containsExactlyElementsOf(notes);
    }

    @Test
    void relayWhenAnotherInstanceHoldsLeaseShouldSendNothingUntilLeaseRunsOut() {
        OutboxRelay first = relay(kafka);
        OutboxRelay second = relay(kafka);
        assertThat(first.relay()).isZero();
        publishInTransaction(TestEvent.of(topic, "order-1", "packed", clock.instant()));

        assertThat(second.relay()).isZero();
        clock.moveBy(PROPERTIES.leaseFor().plusSeconds(1));
        assertThat(second.relay()).isOne();
        assertThat(first.relay()).isZero();
    }

    @Test
    void stopShouldLetAnotherInstanceTakeOverAtOnce() {
        OutboxRelay first = relay(kafka);
        OutboxRelay second = relay(kafka);
        first.relay();
        publishInTransaction(TestEvent.of(topic, "order-1", "packed", clock.instant()));

        first.stop();

        assertThat(second.relay()).isOne();
    }

    @Test
    void relayWhenKafkaIsDownShouldKeepEventWaitingAndPause() {
        TestEvent event = TestEvent.of(topic, "order-1", "packed", clock.instant());
        publishInTransaction(event);
        KafkaTemplate<String, String> down = MessagingTestSupport.kafkaThatIsDown();
        OutboxRelay relay = relay(down);

        assertThat(relay.relay()).isZero();
        assertThat(row(event.eventId())).containsEntry("attempts", 1).containsEntry("published_at", null)
                .containsEntry("failed_at", null);
        assertThat((String) row(event.eventId()).get("last_error")).isNotBlank();

        assertThat(relay.relay()).isZero();
        assertThat(row(event.eventId())).containsEntry("attempts", 1);
        clock.moveBy(PROPERTIES.pauseAfterFailure());
        assertThat(relay.relay()).isZero();
        assertThat(row(event.eventId())).containsEntry("attempts", 2);
        down.getProducerFactory().reset();
    }

    @Test
    void relayWhenKafkaRefusesEventForGoodShouldGiveUpOnItAndSendTheRest() {
        TestEvent tooLarge = TestEvent.of(topic, "order-1", "x".repeat(1_100_000), clock.instant());
        TestEvent next = TestEvent.of(topic, "order-2", "packed", clock.instant());
        publishInTransaction(tooLarge);
        publishInTransaction(next);

        assertThat(relay(kafka).relay()).isOne();

        assertThat(row(tooLarge.eventId())).containsEntry("published_at", null);
        assertThat(row(tooLarge.eventId()).get("failed_at")).isNotNull();
        assertThat((String) row(tooLarge.eventId()).get("last_error")).startsWith("RecordTooLargeException");
        assertThat(row(next.eventId()).get("published_at")).isNotNull();
    }

    private OutboxRelay relay(KafkaTemplate<String, String> template) {
        return new OutboxRelay(outbox, new JobLease(jdbc, clock),
                template, new OutboxTracing(ObservationRegistry.NOOP), PROPERTIES, new SimpleMeterRegistry(), clock);
    }

    private void publishInTransaction(TestEvent event) {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> publisher.publish(event));
    }

    private Map<String, Object> row(UUID eventId) {
        return jdbc.queryForMap("""
                SELECT attempts, last_error, published_at, failed_at FROM messaging.outbox_events WHERE id = ?""",
                eventId);
    }

    /** Reads the topic until count messages have been read, and returns all of them in the order they were read. */
    private List<ConsumerRecord<String, String>> readAtLeast(int count) {
        List<ConsumerRecord<String, String>> all = new ArrayList<>();
        TestTopics.read(topic, record -> {
            all.add(record);
            return all.size() >= count;
        });
        return all;
    }

    private static String note(ConsumerRecord<String, String> record) {
        try {
            return new ObjectMapper().readTree(record.value()).get("note").asText();
        } catch (Exception e) {
            throw new AssertionError("Not JSON: " + record.value(), e);
        }
    }

    private static String header(ConsumerRecord<String, String> record, String name) {
        return EventHeaders.read(record.headers(), name).orElse(null);
    }
}
