package com.binaydungdung.quickcommerce.storenetwork.api;

import java.time.Instant;

public sealed interface ServiceabilityFailure {

    /** No active store delivers to the location. */
    record NotServiceable() implements ServiceabilityFailure {
    }

    /**
     * Active stores deliver to the location, but none is open now. The store is the one that opens first, and
     * {@code opensAt} is when, within the next seven days.
     */
    record StoreClosed(StoreId storeId, String storeName, Instant opensAt) implements ServiceabilityFailure {
    }
}