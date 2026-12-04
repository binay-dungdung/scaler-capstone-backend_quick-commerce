package com.binaydungdung.quickcommerce.inventory.api;

public enum ReservationStatus {
    /** The units are held for the order. */
    ACTIVE,
    /** The order was picked and its units left the store. */
    PICKED,
    /** The units were given back before the hold ran out. */
    RELEASED,
    /** The hold ran out and the units were given back. */
    EXPIRED
}