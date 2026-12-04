package com.binaydungdung.quickcommerce.inventory.api;

/**
 * What customers are told about a product in their store. The exact count is kept from them, so that nobody can read
 * a store's stock from the app.
 */
public enum Availability {
    IN_STOCK,
    /** Still available, but few units are left. */
    FEW_LEFT,
    OUT_OF_STOCK
}