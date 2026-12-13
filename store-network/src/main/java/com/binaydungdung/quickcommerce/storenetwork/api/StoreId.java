package com.binaydungdung.quickcommerce.storenetwork.api;

import com.binaydungdung.quickcommerce.shared.domain.id.Identifier;

import java.util.Objects;
import java.util.UUID;

public record StoreId(UUID value) implements Identifier {

    public StoreId {
        Objects.requireNonNull(value, "StoreId value must not be null");
    }
}