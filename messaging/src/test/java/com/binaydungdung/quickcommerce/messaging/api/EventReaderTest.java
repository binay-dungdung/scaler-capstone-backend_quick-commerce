package com.binaydungdung.quickcommerce.messaging.api;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jdk8.Jdk8Module;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The mapper is set up like Spring Boot's, which skips fields it does not know, so producers can add fields first. */
class EventReaderTest {

    private final EventReader reader = new EventReader(new ObjectMapper()
            .registerModule(new Jdk8Module())
            .registerModule(new JavaTimeModule())
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES));

    @Test
    void readWhenTypeMatchesShouldReturnEvent() {
        ConsumerRecord<String, String> record = record("Note", """
                {"eventId": "4bb19730-07f5-4052-9219-1fa4b5289ffb", "occurredAt": "2026-12-12T10:00:00Z",
                 "text": "packed", "added": "a field this consumer does not know yet"}""");

        assertThat(reader.read(record, Note.class)).contains(new Note(
                UUID.fromString("4bb19730-07f5-4052-9219-1fa4b5289ffb"), Instant.parse("2026-12-12T10:00:00Z"),
                "packed"));
    }

    @Test
    void readWhenTypeIsAnotherOrMissingShouldReturnEmpty() {
        assertThat(reader.read(record("RefundCompleted", "{}"), Note.class)).isEmpty();
        assertThat(reader.read(record(null, "{}"), Note.class)).isEmpty();
    }

    @Test
    void readWhenValueIsNotTheEventShouldThrowException() {
        assertThatThrownBy(() -> reader.read(record("Note", "not json"), Note.class))
                .isInstanceOf(UnreadableEventException.class)
                .hasMessage("The message at test.notes-0@42 is not a readable Note");
        assertThatThrownBy(() -> reader.read(record("Note", "{\"eventId\": \"not a uuid\"}"), Note.class))
                .isInstanceOf(UnreadableEventException.class);
    }

    private static ConsumerRecord<String, String> record(String eventType, String value) {
        ConsumerRecord<String, String> record = new ConsumerRecord<>("test.notes", 0, 42, "key", value);
        if (eventType != null) {
            record.headers().add(new RecordHeader(EventHeaders.EVENT_TYPE, eventType.getBytes(StandardCharsets.UTF_8)));
        }
        return record;
    }

    record Note(UUID eventId, Instant occurredAt, String text) {
    }
}
