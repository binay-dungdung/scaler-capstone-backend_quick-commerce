package com.binaydungdung.quickcommerce.inventory.api;

/** Why units were taken out of stock without being sold. */
public enum WriteOffReason {
    DAMAGED,
    EXPIRED,
    LOST
}