package com.binaydungdung.quickcommerce.ordering.api;

public sealed interface PlaceOrderFailure {

    /** The customer has no checkout with this id. */
    record CheckoutNotFound(CheckoutId checkoutId) implements PlaceOrderFailure {
    }

    /** The checkout's hold ran out and its units went back to the store. */
    record CheckoutExpired(CheckoutId checkoutId) implements PlaceOrderFailure {
    }

    /** The customer checked out again after this checkout, which released its units. */
    record CheckoutReplaced(CheckoutId checkoutId) implements PlaceOrderFailure {
    }
}