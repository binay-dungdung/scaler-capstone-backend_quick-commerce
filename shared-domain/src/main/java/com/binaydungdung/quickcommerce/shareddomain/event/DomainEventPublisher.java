package com.binaydungdung.quickcommerce.shareddomain.event;

public interface DomainEventPublisher {

    void publish(DomainEvent event);
}