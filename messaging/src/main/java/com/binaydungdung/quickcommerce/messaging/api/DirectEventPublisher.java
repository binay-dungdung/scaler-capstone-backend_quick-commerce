package com.binaydungdung.quickcommerce.messaging.api;

import com.binaydungdung.quickcommerce.shared.domain.events.DomainEvent;

/**
 * Sends an event straight to Kafka, without the outbox, for events that come often and are worth little once a newer
 * one exists, such as a rider's location. It waits a short time for Kafka to take the event and returns false if
 * Kafka did not, so the caller can fall back to something else. Nothing is retried later.
 */
public interface DirectEventPublisher {

    boolean publish(DomainEvent event);
}
