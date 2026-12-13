package com.binaydungdung.quickcommerce.shared.domain.events;

public interface DomainEventPublisher {

    void publish(DomainEvent event);
}