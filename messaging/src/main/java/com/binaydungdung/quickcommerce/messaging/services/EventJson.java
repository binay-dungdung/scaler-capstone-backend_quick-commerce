package com.binaydungdung.quickcommerce.messaging.services;

import com.binaydungdung.quickcommerce.shared.domain.events.DomainEvent;
import com.binaydungdung.quickcommerce.shared.domain.id.Identifier;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.databind.ser.std.StdSerializer;

import java.io.IOException;

/**
 * Writes events as JSON with the app's ObjectMapper settings (ISO-8601 times, Optional as its value), and writes an
 * id type such as AccountId as its bare UUID, so an event that still holds one reads the same as one that holds a UUID.
 */
public class EventJson {

    private final ObjectMapper mapper;

    public EventJson(ObjectMapper appMapper) {
        SimpleModule ids = new SimpleModule("event-ids");
        ids.addSerializer(Identifier.class, new IdentifierSerializer());
        this.mapper = appMapper.copy().registerModule(ids);
    }

    public ObjectMapper mapper() {
        return mapper;
    }

    public String write(DomainEvent event) {
        try {
            return mapper.writeValueAsString(event);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Cannot write " + event.getClass().getSimpleName() + " as JSON", e);
        }
    }

    private static final class IdentifierSerializer extends StdSerializer<Identifier> {

        IdentifierSerializer() {
            super(Identifier.class);
        }

        @Override
        public void serialize(Identifier id, JsonGenerator generator, SerializerProvider provider) throws IOException {
            generator.writeString(id.value().toString());
        }
    }
}
