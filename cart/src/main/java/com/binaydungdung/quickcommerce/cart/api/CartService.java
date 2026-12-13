package com.binaydungdung.quickcommerce.cart.api;

import com.binaydungdung.quickcommerce.catalog.api.ProductId;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;

/**
 * Each customer has one cart, for the store that delivers to them. The cart keeps which products and how many of
 * each, and the price each item had when it was last set. Reading the cart shows today's prices, flags the items whose
 * price changed, and tells how likely each item is to be in stock. Nothing is held in the store until checkout.
 */
public interface CartService {

    /** An empty cart with no store when the customer has none. */
    CartDetails getCart(AccountId accountId);

    /**
     * Adds the product or changes its quantity. When the store differs from the cart's, the cart moves to the new store
     * and keeps its items; reading it then shows their availability in the new store.
     */
    Result<CartDetails, CartFailure> setItemQuantity(SetItemQuantityCommand command);

    /** Removing a product that is not in the cart changes nothing. */
    CartDetails removeItem(AccountId accountId, ProductId productId);

    /** Deletes the cart, so the next item starts a new one. */
    void emptyCart(AccountId accountId);
}