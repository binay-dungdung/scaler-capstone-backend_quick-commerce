package com.binaydungdung.quickcommerce.payment.api;

public sealed interface StartPaymentFailure {

    /**
     * No gateway for new payments could open the order: each one did not answer, answered with an error or had its
     * circuit open. The payment is kept without a gateway order; starting it again tries the gateways again.
     */
    record GatewayUnavailable(PaymentId paymentId) implements StartPaymentFailure {
    }
}