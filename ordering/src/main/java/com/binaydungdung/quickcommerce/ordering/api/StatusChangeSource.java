package com.binaydungdung.quickcommerce.ordering.api;

/** Who moved an order to a status. */
public enum StatusChangeSource {
    /** The customer placed or cancelled the order. */
    CUSTOMER,
    /** A store operator or platform admin moved it. */
    STORE,
    /** The rider carrying the order picked it up or delivered it. */
    RIDER,
    /** Its online payment was captured or ran out; no person made the change. */
    PAYMENT
}
