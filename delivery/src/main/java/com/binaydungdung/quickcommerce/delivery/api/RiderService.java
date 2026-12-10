package com.binaydungdung.quickcommerce.delivery.api;

import com.binaydungdung.quickcommerce.identity.api.AccountId;
import com.binaydungdung.quickcommerce.shareddomain.outcome.Result;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;

import java.util.List;
import java.util.Optional;

/**
 * The riders of each store. Someone who runs a store adds an account with the RIDER role to it; the rider then starts
 * and ends shifts. Taking the RIDER role from an account takes it out of its store.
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

    /** The rider becomes AVAILABLE; empty when the account is not a rider. Starting twice changes nothing. */
    Optional<RiderDetails> startShift(AccountId accountId);

    /** The rider becomes OFF_DUTY; empty when the account is not a rider. Ending twice changes nothing. */
    Optional<RiderDetails> endShift(AccountId accountId);
}
