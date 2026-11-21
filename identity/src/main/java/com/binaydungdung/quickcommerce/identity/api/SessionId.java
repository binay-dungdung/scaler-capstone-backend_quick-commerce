package com.binaydungdung.quickcommerce.identity.api;

import com.binaydungdung.quickcommerce.shareddomain.id.Identifier;

import java.util.Objects;
import java.util.UUID;

public record SessionId(UUID value) implements Identifier {

    public SessionId {
        Objects.requireNonNull(value, "SessionId value must not be null");
    }

    public static SessionId newId() {
        return new SessionId(UUID.randomUUID());
    }
}