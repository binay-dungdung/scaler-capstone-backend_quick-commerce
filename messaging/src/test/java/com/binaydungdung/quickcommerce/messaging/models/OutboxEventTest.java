package com.binaydungdung.quickcommerce.messaging.models;

import com.binaydungdung.quickcommerce.messaging.TestEvent;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OutboxEventTest {

    private static final Instant NOW = Instant.parse("2026-12-12T10:00:00Z");

    @Test
    void ofShouldTakeIdRoutingAndTimesFromEvent() {
        UUID causation = UUID.randomUUID();
        TestEvent event = new TestEvent(UUID.randomUUID(), NOW.minusSeconds(1), UUID.randomUUID(),
                Optional.of(causation), "ordering.order-events", "order-1", null, "packed");

        OutboxEvent outboxEvent = OutboxEvent.of(event, "{}", NOW);

        assertThat(outboxEvent.getId()).isEqualTo(event.eventId());
        assertThat(outboxEvent.getTopic()).isEqualTo("ordering.order-events");
        assertThat(outboxEvent.getMessageKey()).isEqualTo("order-1");
        assertThat(outboxEvent.getEventType()).isEqualTo("TestEvent");
        assertThat(outboxEvent.getPayload()).isEqualTo("{}");
        assertThat(outboxEvent.getCorrelationId()).isEqualTo(event.correlationId());
        assertThat(outboxEvent.getCausationId()).isEqualTo(causation);
        assertThat(outboxEvent.getOccurredAt()).isEqualTo(NOW.minusSeconds(1));
        assertThat(outboxEvent.getCreatedAt()).isEqualTo(NOW);
        assertThat(outboxEvent.getPublishedAt()).isNull();
        assertThat(outboxEvent.getAttempts()).isZero();
        assertThat(outboxEvent.isNew()).isTrue();
    }

    @Test
    void ofWhenTopicOrKeyIsBlankOrTooLongShouldThrowException() {
        assertThatThrownBy(() -> OutboxEvent.of(TestEvent.of(" ", "order-1", "x", NOW), "{}", NOW))
                .isInstanceOf(IllegalArgumentException.class).hasMessageStartingWith("topic must have");
        assertThatThrownBy(() -> OutboxEvent.of(TestEvent.of("t", "k".repeat(201), "x", NOW), "{}", NOW))
                .isInstanceOf(IllegalArgumentException.class).hasMessageStartingWith("key must have");
    }
}
