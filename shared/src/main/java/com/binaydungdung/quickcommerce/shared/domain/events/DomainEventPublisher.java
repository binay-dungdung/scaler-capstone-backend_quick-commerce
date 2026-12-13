package com.binaydungdung.quickcommerce.shared.domain.events;

/**
 * Publishes an event when the transaction it is called in commits, and never when it rolls back. The messaging
 * module writes it to the outbox table in that transaction, and a relay sends it to Kafka afterwards.
 */
public interface DomainEventPublisher {

    void publish(DomainEvent event);
}
