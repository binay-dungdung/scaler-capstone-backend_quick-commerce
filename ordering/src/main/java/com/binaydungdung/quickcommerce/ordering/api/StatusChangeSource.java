package com.binaydungdung.quickcommerce.ordering.api;

/** Who moved an order to a status. */
public enum StatusChangeSource {
    /** The customer placed or cancelled the order. */
    CUSTOMER,
    /** A store operator or platform admin moved it. */
    STORE,
    /** Its online payment was captured or ran out; no person made the change. */
    PAYMENT
}
