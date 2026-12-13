package com.binaydungdung.quickcommerce.messaging.api;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.consumer.ConsumerRecord;

import java.util.Optional;

/**
 * Turns a message back into the event it was published from. A topic can carry more than one event type, and a new
 * type can be added before every consumer knows it, so a message of another type is not an error: read returns empty
 * and the consumer moves on.
 */
public class EventReader {

    private final ObjectMapper json;

    public EventReader(ObjectMapper json) {
        this.json = json;
    }

    public <T> Optional<T> read(ConsumerRecord<String, String> record, Class<T> type) {
        String eventType = EventHeaders.read(record.headers(), EventHeaders.EVENT_TYPE).orElse(null);
        if (!type.getSimpleName().equals(eventType)) {
            return Optional.empty();
        }
        try {
            return Optional.of(json.readValue(record.value(), type));
        } catch (JsonProcessingException | IllegalArgumentException e) {
            throw new UnreadableEventException("The message at " + record.topic() + "-" + record.partition() + "@"
                    + record.offset() + " is not a readable " + eventType, e);
        }
    }
}
