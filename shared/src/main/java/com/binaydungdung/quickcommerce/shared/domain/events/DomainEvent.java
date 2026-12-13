package com.binaydungdung.quickcommerce.shared.domain.events;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface DomainEvent {

    UUID eventId();
    Instant occurredAt();
    UUID correlationId();
    Optional<UUID> causationId();
}