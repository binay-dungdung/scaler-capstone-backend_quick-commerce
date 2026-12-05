package com.binaydungdung.quickcommerce.payment.gateway;

import java.util.Objects;

public record GatewayOrder(String id) {

    public GatewayOrder {
        Objects.requireNonNull(id, "id must not be null");
    }
}