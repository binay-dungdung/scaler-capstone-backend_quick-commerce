package com.binaydungdung.quickcommerce.payment.api;

public sealed interface StartPaymentFailure {

    /**
     * The gateway did not answer or answered with an error. The payment is kept without a gateway order; starting it
     * again tries the gateway again.
     */
    record GatewayUnavailable(PaymentId paymentId) implements StartPaymentFailure {
    }
}