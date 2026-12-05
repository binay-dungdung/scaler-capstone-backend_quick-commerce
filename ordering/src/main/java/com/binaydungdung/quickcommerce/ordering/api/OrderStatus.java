package com.binaydungdung.quickcommerce.ordering.api;

/**
 * An order moves forward one step at a time: CONFIRMED, PICKING, PACKED, OUT_FOR_DELIVERY, DELIVERED. It can be
 * CANCELLED while it is CONFIRMED or PICKING, before its units leave the shelves. DELIVERED and CANCELLED are final.
 */
public enum OrderStatus {
    /** Placed and accepted by the store. Its units are held until they are picked. */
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