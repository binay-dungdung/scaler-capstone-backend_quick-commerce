package com.binaydungdung.quickcommerce.payment.api;

import com.binaydungdung.quickcommerce.shared.domain.money.Money;

import java.time.Instant;
import java.util.UUID;

/**
 * The refund of a whole payment. gatewayRefundId is set once the gateway took the refund. failureReason is the
 * gateway's reason for the latest failure; lastError is why the latest call to the gateway did not get an answer.
 * round starts at 1 and goes up each time a failed refund is sent again.
 */
public record RefundDetails(
        RefundId id,
        PaymentId paymentId,
        UUID orderId,
        Money amount,
        RefundReason reason,
        RefundStatus status,
        GatewayName gateway,
        String gatewayRefundId,
        int round,
        int attempts,
        String lastError,
        String failureReason,
        Instant createdAt,
        Instant refundedAt,
        Instant failedAt
) {
}
