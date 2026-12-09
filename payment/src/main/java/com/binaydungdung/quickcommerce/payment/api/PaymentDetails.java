package com.binaydungdung.quickcommerce.payment.api;

import com.binaydungdung.quickcommerce.identity.api.AccountId;
import com.binaydungdung.quickcommerce.shareddomain.money.Money;

import java.time.Instant;
import java.util.UUID;

/**
 * gateway is the gateway that holds the payment's gateway order, and gatewayOrderId is what the app hands to that
 * gateway's checkout screen; both are null only while no gateway could be reached. paidAt and gatewayPaymentId are
 * set once the gateway captured the money, which can also happen after the payment expired or was cancelled: then
 * the money has to go back to the customer. lastFailureReason is the gateway's reason for the latest failed attempt.
 * refund is the payment's refund, or null while it has none.
 */
public record PaymentDetails(
        PaymentId id,
        UUID orderId,
        AccountId accountId,
        Money amount,
        PaymentStatus status,
        GatewayName gateway,
        String gatewayOrderId,
        String gatewayPaymentId,
        int failedAttempts,
        String lastFailureReason,
        Instant createdAt,
        Instant expiresAt,
        Instant paidAt,
        RefundDetails refund
) {

    /** The gateway captured the money after the payment had ended. */
    public boolean paidAfterEnd() {
        return paidAt != null && status != PaymentStatus.PAID;
    }
}