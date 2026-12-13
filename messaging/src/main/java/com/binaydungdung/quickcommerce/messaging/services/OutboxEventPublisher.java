package com.binaydungdung.quickcommerce.messaging.services;

import com.binaydungdung.quickcommerce.messaging.models.OutboxEvent;
import com.binaydungdung.quickcommerce.messaging.repositories.OutboxEventRepository;
import com.binaydungdung.quickcommerce.shared.domain.events.DomainEvent;
import com.binaydungdung.quickcommerce.shared.domain.events.DomainEventPublisher;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;

/**
 * Publishes by writing the event to the outbox table in the caller's transaction, so the event exists if and only if
 * the change it is about is committed, and nothing waits on Kafka. {@link OutboxRelay} sends it afterwards. Publishing
 * outside a transaction is a bug, so it fails instead of writing an event nothing guards. The event keeps the
 * traceparent of the current trace, so the relay can send it in the same trace.
 */
public class OutboxEventPublisher implements DomainEventPublisher {

    private final OutboxEventRepository outbox;
    private final EventJson json;
    private final OutboxTracing tracing;
    private final Clock clock;

    public OutboxEventPublisher(OutboxEventRepository outbox, EventJson json, OutboxTracing tracing, Clock clock) {
        this.outbox = outbox;
        this.json = json;
        this.tracing = tracing;
        this.clock = clock;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void publish(DomainEvent event) {
        outbox.save(OutboxEvent.of(event, json.write(event), tracing.currentTraceParent(), clock.instant()));
    }
}
