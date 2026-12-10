package com.binaydungdung.quickcommerce.delivery.api;

/** A delivery moves forward one step at a time and never back, except that a rider leaving puts ASSIGNED back. */
public enum DeliveryStatus {
    /** Packed, and no rider is free at the store yet. */
    WAITING_FOR_RIDER,
    /** Given to a rider, who is on the way to the store. Goes back to WAITING_FOR_RIDER if the rider leaves. */
    ASSIGNED,
    /** The rider has the order; the order is OUT_FOR_DELIVERY. */
    PICKED_UP,
    /** The order is DELIVERED. */
    DELIVERED
}
