package com.binaydungdung.quickcommerce.delivery.api;

/** Whether a rider can be given an order. */
public enum RiderStatus {
    /** Not on a shift. */
    OFF_DUTY,
    /** On a shift and free. */
    AVAILABLE,
    /** Given an order, from then until they deliver it. */
    ON_DELIVERY
}
