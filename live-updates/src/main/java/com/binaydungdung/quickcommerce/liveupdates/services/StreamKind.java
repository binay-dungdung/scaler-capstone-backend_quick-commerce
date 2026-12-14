package com.binaydungdung.quickcommerce.liveupdates.services;

/** The three streams, used to tag their metrics. */
public enum StreamKind {
    /** A customer following one of their orders. */
    ORDER,
    /** A rider waiting for orders and following the one they have. */
    RIDER,
    /** Store staff following the orders of a store they run. */
    STORE_ORDERS;

    public String tag() {
        return name().toLowerCase().replace('_', '-');
    }
}
