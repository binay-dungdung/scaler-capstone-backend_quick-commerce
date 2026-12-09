package com.binaydungdung.quickcommerce.ordering.api;

/**
 * An order moves forward one step at a time: CONFIRMED, PICKING, PACKED, OUT_FOR_DELIVERY, DELIVERED. An order paid
 * online starts one step earlier, at PAYMENT_PENDING, and only its payment moves it on: to CONFIRMED when the gateway
 * captured the money, or to CANCELLED when nobody paid in time. Any order can be CANCELLED while it is CONFIRMED or
 * PICKING, before its units leave the shelves. DELIVERED and CANCELLED are final.
 */
public enum OrderStatus {
    /** Paid online and waiting for the gateway to capture the money. Its units are held; the store cannot start it. */
    PAYMENT_PENDING,
    /** Placed and accepted by the store, and paid if it is paid online. Its units are held until they are picked. */
    CONFIRMED,
    /** The store is collecting the items. */
    PICKING,
    /** Packed: its units have left the store's stock. */
    PACKED,
    OUT_FOR_DELIVERY,
    DELIVERED,
    /** Its held units went back to the store. */
    CANCELLED
}
