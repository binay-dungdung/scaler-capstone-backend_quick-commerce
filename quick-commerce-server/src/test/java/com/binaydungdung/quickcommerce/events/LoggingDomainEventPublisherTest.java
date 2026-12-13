package com.binaydungdung.quickcommerce.events;

import com.binaydungdung.quickcommerce.shared.domain.events.DomainEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@ExtendWith(OutputCaptureExtension.class)
class LoggingDomainEventPublisherTest {

    private final LoggingDomainEventPublisher publisher = new LoggingDomainEventPublisher();

    @Test
    void publishShouldLogEventTypeAndIds(CapturedOutput output) {
        UUID orderId = UUID.randomUUID();
        StockReserved event = new StockReserved(
                UUID.randomUUID(), Instant.parse("2026-11-17T10:15:30Z"), orderId, Optional.empty(), "+919800000000");

        publisher.publish(event);

        assertThat(output).contains(
                "type=StockReserved",
                "eventId=" + event.eventId(),
                "correlationId=" + orderId,
                "causationId=-",
                "occurredAt=2026-11-17T10:15:30Z");
    }

    @Test
    void publishShouldNeverLogPayload(CapturedOutput output) {
        StockReserved event = new StockReserved(
                UUID.randomUUID(), Instant.now(), UUID.randomUUID(), Optional.of(UUID.randomUUID()), "+919800000000");

        publisher.publish(event);

        assertThat(output).doesNotContain("+919800000000");
    }

    @Test
    void publishWhenEventIsNullShouldThrowException() {
        assertThatThrownBy(() -> publisher.publish(null))
                .isInstanceOf(NullPointerException.class);
    }

    private record StockReserved(
            UUID eventId, Instant occurredAt, UUID correlationId, Optional<UUID> causationId, String customerPhone)
            implements DomainEvent {
    }
}