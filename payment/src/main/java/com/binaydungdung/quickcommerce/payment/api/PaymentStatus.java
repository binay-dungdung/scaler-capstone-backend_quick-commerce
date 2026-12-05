package com.binaydungdung.quickcommerce.payment.api;

/**
 * A payment starts PENDING and ends once. A failed attempt, such as a declined card, does not end it: the customer can
 * try again until it expires.
 */
public enum PaymentStatus {
    /** Waiting for the customer to pay at the gateway. */
    PENDING,
    /** The gateway captured the money. */
    PAID,
    /** Nobody paid before expiresAt. */
    EXPIRED,
    /** The order was cancelled before it was paid. */
    CANCELLED
}