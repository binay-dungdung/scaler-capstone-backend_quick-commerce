package com.binaydungdung.quickcommerce.cart.api;

/**
 * How likely the cart's store is to have the item, as the availability check shows it. It is a hint for the customer,
 * not a promise: units are held only at checkout.
 */
public enum ItemAvailability {
    IN_STOCK,
    FEW_LEFT,
    OUT_OF_STOCK,
    /** The product was taken out of the catalog after it was added. */
    NO_LONGER_SOLD
}