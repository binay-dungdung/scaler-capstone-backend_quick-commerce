package com.binaydungdung.quickcommerce.payment.api;

import java.util.UUID;

public sealed interface CancelPaymentFailure {

    record PaymentNotFound(UUID orderId) implements CancelPaymentFailure {
    }

    /** The money was already captured, so it has to be refunded instead. */
    record AlreadyPaid(PaymentId paymentId) implements CancelPaymentFailure {
    }
}