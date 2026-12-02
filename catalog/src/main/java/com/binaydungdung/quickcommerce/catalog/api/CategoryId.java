package com.binaydungdung.quickcommerce.catalog.api;

import com.binaydungdung.quickcommerce.shareddomain.id.Identifier;

import java.util.Objects;
import java.util.UUID;

public record CategoryId(UUID value) implements Identifier {

    public CategoryId {
        Objects.requireNonNull(value, "CategoryId value must not be null");
    }
}