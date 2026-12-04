package com.binaydungdung.quickcommerce.inventory.domain;

/** What changed a store's stock. */
public enum MovementKind {
    /** Units arrived: on hand goes up. */
    RECEIVED,
    /** Units could not be sold: on hand goes down. */
    WRITTEN_OFF,
    /** Units were held for an order: reserved goes up. */
    RESERVED,
    /** A held order was picked: on hand and reserved both go down. */
    PICKED,
    /** A hold was given back: reserved goes down. */
    RELEASED,
    /** A hold ran out: reserved goes down. */
    EXPIRED
}