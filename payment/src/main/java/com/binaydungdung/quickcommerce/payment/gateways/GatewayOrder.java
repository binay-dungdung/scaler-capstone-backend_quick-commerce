package com.binaydungdung.quickcommerce.payment.gateways;

import java.util.Objects;

/**
 * An order opened at a gateway. clientSecret is what the gateway's checkout screen needs besides the id, for a gateway
 * that has one, such as Stripe's PaymentIntent client secret; it is null for the others.
 */
public record GatewayOrder(String id, String clientSecret) {

    public GatewayOrder {
        Objects.requireNonNull(id, "id must not be null");
    }

    /** An order whose checkout screen needs only its id. */
    public GatewayOrder(String id) {
        this(id, null);
    }

    /** The client secret is left out, so that it never reaches a log. */
    @Override
    public String toString() {
        return "GatewayOrder[id=" + id + "]";
    }
}
