package com.binaydungdung.quickcommerce.shared.testing;

import com.binaydungdung.quickcommerce.shared.domain.events.DomainEvent;
import com.binaydungdung.quickcommerce.shared.domain.events.DomainEventPublisher;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Keeps published events in memory instead of writing them to the outbox, for the tests of modules that publish but
 * do not have the messaging module. Unlike the outbox, it keeps an event even when its transaction rolls back.
 */
public class RecordingEventPublisher implements DomainEventPublisher {

    private final List<DomainEvent> events = new CopyOnWriteArrayList<>();

    @Override
    public void publish(DomainEvent event) {
        events.add(event);
    }

    /** Events of the type, in the order they were published. */
    public <T extends DomainEvent> List<T> published(Class<T> type) {
        return events.stream().filter(type::isInstance).map(type::cast).toList();
    }

    public void clear() {
        events.clear();
    }
}
