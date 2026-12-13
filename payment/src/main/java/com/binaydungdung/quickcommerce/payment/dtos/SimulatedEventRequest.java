package com.binaydungdung.quickcommerce.payment.dtos;

import com.binaydungdung.quickcommerce.payment.api.GatewayEvent;
import com.binaydungdung.quickcommerce.payment.api.RefundId;
import com.binaydungdung.quickcommerce.shared.domain.money.Money;

import java.math.BigDecimal;
import java.util.Currency;
import java.util.Optional;
import java.util.UUID;

/**
 * A webhook event as the gateway sends it. Only the fields of the event's type need a value; the gateway may add
 * fields we do not read. A refund event names our refund id and round, as the gateway got them with the refund.
 */
public record SimulatedEventRequest(
        String id,
        String type,
        String gatewayOrderId,
        String gatewayPaymentId,
        BigDecimal amount,
        String currency,
        String failureReason,
        UUID refundId,
        Integer refundRound,
        String gatewayRefundId
) {

    static final String PAYMENT_CAPTURED = "payment.captured";
    static final String PAYMENT_FAILED = "payment.failed";
    static final String REFUND_PROCESSED = "refund.processed";
    static final String REFUND_FAILED = "refund.failed";

    /**
     * Empty for a type we do not act on: the gateway sends many types, and answering them 2xx stops it from sending
     * them again. Throws IllegalArgumentException when a field the type needs is missing or invalid.
     */
    public Optional<GatewayEvent> toEvent() {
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
        if (REFUND_PROCESSED.equals(type) || REFUND_FAILED.equals(type)) {
            if (refundId == null || refundRound == null) {
                throw new IllegalArgumentException("refundId and refundRound must be set");
            }
            return Optional.of(REFUND_PROCESSED.equals(type)
                    ? new GatewayEvent.RefundSucceeded(id, new RefundId(refundId), refundRound, gatewayRefundId)
                    : new GatewayEvent.RefundFailed(id, new RefundId(refundId), refundRound, gatewayRefundId,
                    failureReason));
        }
        if (id == null || id.isBlank() || type == null || type.isBlank()) {
            throw new IllegalArgumentException("id and type must be set");
        }
        return Optional.empty();
    }
}