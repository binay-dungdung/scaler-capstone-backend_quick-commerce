package com.binaydungdung.quickcommerce.payment.api;

import java.util.Objects;

/**
 * What the app needs to open the gateway's checkout screen for a payment that can still be paid. publicKey is the
 * gateway's key for apps: Razorpay's key id or Stripe's publishable key; the simulated gateway has none. clientSecret
 * is Stripe's PaymentIntent client secret and null for the other gateways. Both are meant for the paying customer's
 * app, and the client secret for nobody else.
 */
public record PaymentCheckout(GatewayName gateway, String gatewayOrderId, String publicKey, String clientSecret) {

    public PaymentCheckout {
        Objects.requireNonNull(gateway, "gateway must not be null");
        Objects.requireNonNull(gatewayOrderId, "gatewayOrderId must not be null");
    }

    /** The client secret is left out, so that it never reaches a log. */
    @Override
    public String toString() {
        return "PaymentCheckout[gateway=" + gateway + ", gatewayOrderId=" + gatewayOrderId + "]";
    }
}
