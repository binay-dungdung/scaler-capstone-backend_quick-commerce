package com.binaydungdung.quickcommerce.payment.api;

public enum GatewayEventOutcome {
    /** The event changed the payment. */
    APPLIED,
    /** An event with this id was already handled. */
    DUPLICATE,
    /** The event changes nothing, such as a failed attempt after the payment ended, or an unknown gateway order. */
    IGNORED
}