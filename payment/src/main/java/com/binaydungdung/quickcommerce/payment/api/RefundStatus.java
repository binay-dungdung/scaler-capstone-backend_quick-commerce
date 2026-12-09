package com.binaydungdung.quickcommerce.payment.api;

/**
 * A refund starts PENDING and the refund job sends it to the payment's gateway. FAILED is the only status a person
 * acts on: sending it again moves it back to PENDING.
 */
public enum RefundStatus {
    /** Waiting to be sent to the gateway. */
    PENDING,
    /** The gateway took it; the money is on its way to the customer, which can take days. */
    PROCESSING,
    /** The gateway says the money went back to the customer. */
    REFUNDED,
    /** The gateway refused it or could not pay it out; the money has not reached the customer. */
    FAILED
}
