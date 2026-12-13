package com.binaydungdung.quickcommerce.shared.domain.events;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Something that happened in one module that other modules may want to act on. topic is the Kafka topic it goes to
 * and key picks the partition: events with the same key, such as the same order, are read in the order they were
 * published. An event is written as JSON, so it holds plain values (ids as UUIDs, money as amount and currency) and
 * not a module's own types, and a field is only ever added, never renamed or removed.
 */
public interface DomainEvent {

    UUID eventId();
    Instant occurredAt();
    UUID correlationId();
    Optional<UUID> causationId();
    String topic();
    String key();
}
