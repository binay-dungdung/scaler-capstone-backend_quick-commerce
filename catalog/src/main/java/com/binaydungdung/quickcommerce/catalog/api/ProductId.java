package com.binaydungdung.quickcommerce.catalog.api;

import com.binaydungdung.quickcommerce.shared.domain.id.Identifier;

import java.util.Objects;
import java.util.UUID;

public record ProductId(UUID value) implements Identifier {

    public ProductId {
        Objects.requireNonNull(value, "ProductId value must not be null");
    }
}