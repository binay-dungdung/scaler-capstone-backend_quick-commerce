package com.binaydungdung.quickcommerce.storenetwork.api;

import com.binaydungdung.quickcommerce.shared.domain.geo.GeoPoint;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;

import java.util.Optional;

/**
 * The dark stores and the area each one delivers to. A store delivers to every location within its service radius,
 * measured in a straight line from the store.
 */
public interface StoreNetworkService {

    DarkStoreDetails addDarkStore(AddDarkStoreCommand command);

    Optional<DarkStoreDetails> findDarkStore(StoreId id);

    /**
     * Finds the store that delivers to the location now: the nearest active store that covers the location and is
     * open. Fails with NotServiceable or StoreClosed.
     */
    Result<ServingStore, ServiceabilityFailure> findServingStore(GeoPoint location);
}