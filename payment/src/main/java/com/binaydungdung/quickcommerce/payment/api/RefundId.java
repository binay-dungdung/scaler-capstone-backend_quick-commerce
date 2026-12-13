package com.binaydungdung.quickcommerce.payment.api;

import com.binaydungdung.quickcommerce.shared.domain.id.Identifier;

import java.util.Objects;
import java.util.UUID;

public record RefundId(UUID value) implements Identifier {

    public RefundId {
        Objects.requireNonNull(value, "RefundId value must not be null");
    }
}
