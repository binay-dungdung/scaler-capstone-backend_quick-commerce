package com.binaydungdung.quickcommerce.ordering.api;

import com.binaydungdung.quickcommerce.shareddomain.id.Identifier;

import java.util.Objects;
import java.util.UUID;

public record CheckoutId(UUID value) implements Identifier {

    public CheckoutId {
        Objects.requireNonNull(value, "CheckoutId value must not be null");
    }
}