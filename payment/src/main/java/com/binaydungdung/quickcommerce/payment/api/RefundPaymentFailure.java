package com.binaydungdung.quickcommerce.payment.api;

import java.util.UUID;

public sealed interface RefundPaymentFailure {

    record PaymentNotFound(UUID orderId) implements RefundPaymentFailure {
    }

    /** Only a PAID payment is refunded this way; money captured after a payment ended is refunded on its own. */
    record NotPaid(PaymentId paymentId, PaymentStatus status) implements RefundPaymentFailure {
    }
}
