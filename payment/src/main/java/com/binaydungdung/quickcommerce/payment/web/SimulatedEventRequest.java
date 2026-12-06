package com.binaydungdung.quickcommerce.payment.web;

import com.binaydungdung.quickcommerce.payment.api.GatewayEvent;
import com.binaydungdung.quickcommerce.shareddomain.money.Money;

import java.math.BigDecimal;
import java.util.Currency;
import java.util.Optional;

/**
 * A webhook event as the gateway sends it. Only the fields of the event's type need a value; the gateway may add
 * fields we do not read.
 */
public record SimulatedEventRequest(
        String id,
        String type,
        String gatewayOrderId,
        String gatewayPaymentId,
        BigDecimal amount,
        String currency,
        String failureReason
) {

    static final String PAYMENT_CAPTURED = "payment.captured";
    static final String PAYMENT_FAILED = "payment.failed";

    /**
     * Empty for a type we do not act on: the gateway sends many types, and answering them 2xx stops it from sending
     * them again. Throws IllegalArgumentException when a field the type needs is missing or invalid.
     */
    Optional<GatewayEvent> toEvent() {
        if (PAYMENT_CAPTURED.equals(type)) {
            if (amount == null || currency == null) {
                throw new IllegalArgumentException("amount and currency must be set");
            }
            return Optional.of(new GatewayEvent.PaymentCaptured(id, gatewayOrderId, gatewayPaymentId,
                    new Money(amount, Currency.getInstance(currency))));
        }
        if (PAYMENT_FAILED.equals(type)) {
            return Optional.of(new GatewayEvent.PaymentAttemptFailed(id, gatewayOrderId, gatewayPaymentId,
                    failureReason));
        }
        if (id == null || id.isBlank() || type == null || type.isBlank()) {
            throw new IllegalArgumentException("id and type must be set");
        }
        return Optional.empty();
    }
}