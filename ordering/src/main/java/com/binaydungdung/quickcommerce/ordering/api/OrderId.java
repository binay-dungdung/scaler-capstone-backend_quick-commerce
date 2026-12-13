package com.binaydungdung.quickcommerce.ordering.api;

import com.binaydungdung.quickcommerce.shared.domain.id.Identifier;

import java.util.Objects;
import java.util.UUID;

public record OrderId(UUID value) implements Identifier {

    public OrderId {
        Objects.requireNonNull(value, "OrderId value must not be null");
    }
}