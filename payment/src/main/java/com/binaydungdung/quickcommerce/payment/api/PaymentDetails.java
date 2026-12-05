package com.binaydungdung.quickcommerce.payment.api;

import com.binaydungdung.quickcommerce.identity.api.AccountId;
import com.binaydungdung.quickcommerce.shareddomain.money.Money;

import java.time.Instant;
import java.util.UUID;

/**
 * gatewayOrderId is what the app hands to the gateway's checkout screen; it is null only while the gateway could not
 * be reached. paidAt and gatewayPaymentId are set once the gateway captured the money, which can also happen after
 * the payment expired or was cancelled: then the money has to go back to the customer. lastFailureReason is the
 * gateway's reason for the latest failed attempt.
 */
public record PaymentDetails(
        PaymentId id,
        UUID orderId,
        AccountId accountId,
        Money amount,
        PaymentStatus status,
        String gatewayOrderId,
        String gatewayPaymentId,
        int failedAttempts,
        String lastFailureReason,
        Instant createdAt,
        Instant expiresAt,
        Instant paidAt
) {

    /** The gateway captured the money after the payment had ended. */
    public boolean paidAfterEnd() {
        return paidAt != null && status != PaymentStatus.PAID;
    }
}