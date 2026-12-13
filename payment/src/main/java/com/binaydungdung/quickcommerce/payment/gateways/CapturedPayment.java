package com.binaydungdung.quickcommerce.payment.gateways;

import com.binaydungdung.quickcommerce.shared.domain.money.Money;

import java.util.Objects;

/** A payment the gateway captured for one of its orders. */
public record CapturedPayment(String gatewayPaymentId, Money amount) {

    public CapturedPayment {
        Objects.requireNonNull(gatewayPaymentId, "gatewayPaymentId must not be null");
        Objects.requireNonNull(amount, "amount must not be null");
    }
}