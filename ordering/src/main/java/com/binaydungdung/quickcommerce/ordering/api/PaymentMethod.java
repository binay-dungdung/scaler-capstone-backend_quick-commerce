package com.binaydungdung.quickcommerce.ordering.api;

/** How the customer pays. */
public enum PaymentMethod {
    CASH_ON_DELIVERY,
    /** Paid at a payment gateway before the store starts the order. */
    ONLINE
}
