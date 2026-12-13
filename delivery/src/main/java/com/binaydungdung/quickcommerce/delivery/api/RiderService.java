package com.binaydungdung.quickcommerce.delivery.api;

import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.shared.domain.geo.GeoPoint;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * The riders of each store. Someone who runs a store adds an account with the RIDER role to it; the rider then starts
 * and ends shifts. Taking the RIDER role from an account takes it out of its store. A rider who leaves a store while
 * given an order they have not picked up yet gives it back, and the store's next free rider gets it.
 */
public interface RiderService {

    /**
     * Puts the account in the store as a rider, OFF_DUTY. Adding a rider to the store they are already at changes
     * nothing and answers with them as they are.
     */
    Result<RiderDetails, AddRiderFailure> addRider(StoreId storeId, AccountId accountId, AccountId addedBy);

    /** Returns false when the account is not a rider at the store. */
    boolean removeRider(StoreId storeId, AccountId accountId);

    /** The store's riders, the earliest added first. */
    List<RiderDetails> listRiders(StoreId storeId);

    /** Empty when the account is not a rider at any store. */
    Optional<RiderDetails> findRider(AccountId accountId);

    /**
     * An OFF_DUTY rider becomes AVAILABLE and is given the order that has waited longest at their store, if any.
     * Empty when the account is not a rider. Starting twice, or while ON_DELIVERY, changes nothing.
     */
    Optional<RiderDetails> startShift(AccountId accountId);

    /** An AVAILABLE rider becomes OFF_DUTY. Ending twice changes nothing; a rider ON_DELIVERY cannot end it. */
    Result<RiderDetails, EndShiftFailure> endShift(AccountId accountId);

    /** Keeps where the rider is now, for customers to follow their order. Returns false when it is not a rider. */
    boolean recordLocation(AccountId accountId, GeoPoint location);

    /**
     * Keeps where the rider was at the given time, unless a newer point is already kept. Returns false when it is not
     * a rider or the point is older than the one kept.
     */
    boolean recordLocation(AccountId accountId, GeoPoint location, Instant at);
}
