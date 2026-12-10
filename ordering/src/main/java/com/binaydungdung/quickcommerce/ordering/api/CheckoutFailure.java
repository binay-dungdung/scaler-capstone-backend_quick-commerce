package com.binaydungdung.quickcommerce.ordering.api;

import com.binaydungdung.quickcommerce.catalog.api.ProductId;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;

import java.time.Instant;
import java.util.List;

/** Why a checkout was refused. Nothing is held in the store after any of these. */
public sealed interface CheckoutFailure {

    /** No active store delivers to the address. */
    record NotServiceable() implements CheckoutFailure {
    }

    /** Stores deliver to the address but none is open now; the first one opens at opensAt. */
    record StoreClosed(Instant opensAt) implements CheckoutFailure {
    }

    record CartEmpty() implements CheckoutFailure {
    }

    /**
     * The cart is for another store than the one that delivers to the address now. Setting any item with the new
     * store moves the cart, and the customer sees what that store has before checking out.
     */
    record CartForAnotherStore(StoreId cartStoreId, StoreId servingStoreId) implements CheckoutFailure {
    }

    /** These products were taken out of the catalog after they were added. */
    record NoLongerSold(List<ProductId> productIds) implements CheckoutFailure {

        public NoLongerSold {
            productIds = List.copyOf(productIds);
        }
    }

    /** The cart has more of these products than one order may have now. */
    record AboveMaxPerOrder(List<ProductLimit> products) implements CheckoutFailure {

        public AboveMaxPerOrder {
            products = List.copyOf(products);
        }
    }

    record ProductLimit(ProductId productId, int quantity, int maxPerOrder) {
    }

    /** The store has too few units of these products. */
    record OutOfStock(List<Shortage> shortages) implements CheckoutFailure {

        public OutOfStock {
            shortages = List.copyOf(shortages);
        }
    }

    /** available is how many units the store had when the checkout failed. */
    record Shortage(ProductId productId, int requested, int available) {
    }

    /** The store has more orders than its riders can deliver soon; checking out again later may work. */
    record StoreBusy(StoreId storeId) implements CheckoutFailure {
    }

    /** Another checkout of the same customer started at the same moment and won. */
    record CheckoutInProgress() implements CheckoutFailure {
    }
}