package com.binaydungdung.quickcommerce.messaging;

import com.binaydungdung.quickcommerce.shared.domain.events.DomainEvent;
import com.binaydungdung.quickcommerce.shared.domain.id.Identifier;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** An event for the messaging tests. topic is a field, so each test can use a topic of its own. */
public record TestEvent(
        UUID eventId,
        Instant occurredAt,
        UUID correlationId,
        Optional<UUID> causationId,
        String topic,
        String key,
        OrderNumber order,
        String note
) implements DomainEvent {

    public static TestEvent of(String topic, String key, String note, Instant at) {
        return new TestEvent(UUID.randomUUID(), at, UUID.randomUUID(), Optional.empty(), topic, key,
                new OrderNumber(UUID.fromString("9d8c7b6a-5f4e-4d3c-8b2a-1f0e9d8c7b6a")), note);
    }

    /** Stands for a module's id type, which an event should not hold but may. */
    public record OrderNumber(UUID value) implements Identifier {
    }
}
