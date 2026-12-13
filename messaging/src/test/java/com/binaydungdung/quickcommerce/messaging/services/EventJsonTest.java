package com.binaydungdung.quickcommerce.messaging.services;

import com.binaydungdung.quickcommerce.messaging.TestEvent;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jdk8.Jdk8Module;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** The app mapper is set up like Spring Boot's: ISO-8601 times and Optional written as its value. */
class EventJsonTest {

    private final ObjectMapper appMapper = new ObjectMapper()
            .registerModule(new Jdk8Module())
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    private final EventJson json = new EventJson(appMapper);

    @Test
    void writeShouldWriteIdTypesAsBareUuidsAndTimesAsIso() throws Exception {
        TestEvent event = TestEvent.of("test.events", "order-1", "packed", Instant.parse("2026-12-12T10:00:00Z"));

        JsonNode written = appMapper.readTree(json.write(event));

        assertThat(written.get("order").isTextual()).isTrue();
        assertThat(written.get("order").asText()).isEqualTo("9d8c7b6a-5f4e-4d3c-8b2a-1f0e9d8c7b6a");
        assertThat(written.get("occurredAt").asText()).isEqualTo("2026-12-12T10:00:00Z");
        assertThat(written.get("eventId").asText()).isEqualTo(event.eventId().toString());
        assertThat(written.get("causationId").isNull()).isTrue();
    }

    @Test
    void createShouldLeaveAppMapperAsItWas() throws Exception {
        new EventJson(appMapper);

        assertThat(appMapper.writeValueAsString(new TestEvent.OrderNumber(
                UUID.fromString("9d8c7b6a-5f4e-4d3c-8b2a-1f0e9d8c7b6a"))))
                .isEqualTo("{\"value\":\"9d8c7b6a-5f4e-4d3c-8b2a-1f0e9d8c7b6a\"}");
    }
}
