package com.binaydungdung.quickcommerce.ordering.models;

public enum CheckoutStatus {
    /** Its units are held until expiresAt, waiting for the customer to place the order. */
    OPEN,
    /** It became an order, which now holds its units. */
    ORDERED,
    /** The customer checked out again, and its units were released. */
    REPLACED
}