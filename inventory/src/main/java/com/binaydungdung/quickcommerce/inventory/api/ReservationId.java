package com.binaydungdung.quickcommerce.inventory.api;

import com.binaydungdung.quickcommerce.shared.domain.id.Identifier;

import java.util.Objects;
import java.util.UUID;

public record ReservationId(UUID value) implements Identifier {

    public ReservationId {
        Objects.requireNonNull(value, "ReservationId value must not be null");
    }
}