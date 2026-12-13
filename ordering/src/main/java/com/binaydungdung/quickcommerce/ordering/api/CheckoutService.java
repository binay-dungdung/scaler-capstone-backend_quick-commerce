package com.binaydungdung.quickcommerce.ordering.api;

import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;

/**
 * Checkout is the step before the order: it takes the customer's cart at today's prices and holds every unit in the
 * store that delivers to the address, for a few minutes. A customer has at most one checkout holding units: a new
 * checkout releases the units of the previous one.
 */
public interface CheckoutService {

    /**
     * Checks that a store delivers to the address now and that the cart is for that store, then holds every item.
     * Either every item is held or none is; an OutOfStock failure lists every item the store has too few of.
     */
    Result<CheckoutDetails, CheckoutFailure> startCheckout(StartCheckoutCommand command);
}