package com.binaydungdung.quickcommerce.events;

import com.binaydungdung.quickcommerce.shared.domain.events.DomainEvent;
import com.binaydungdung.quickcommerce.shared.domain.events.DomainEventPublisher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Objects;

@Component
public class LoggingDomainEventPublisher implements DomainEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(LoggingDomainEventPublisher.class);

    @Override
    public void publish(DomainEvent event) {
        Objects.requireNonNull(event, "event must not be null");
        log.info("domain-event type={} eventId={} correlationId={} causationId={} occurredAt={}",
                event.getClass().getSimpleName(),
                event.eventId(),
                event.correlationId(),
                event.causationId().map(Object::toString).orElse("-"),
                event.occurredAt());
    }
}