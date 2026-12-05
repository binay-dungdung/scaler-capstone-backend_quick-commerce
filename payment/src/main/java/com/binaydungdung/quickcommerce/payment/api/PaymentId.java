package com.binaydungdung.quickcommerce.payment.api;

import com.binaydungdung.quickcommerce.shareddomain.id.Identifier;

import java.util.Objects;
import java.util.UUID;

public record PaymentId(UUID value) implements Identifier {

    public PaymentId {
        Objects.requireNonNull(value, "PaymentId value must not be null");
    }
}