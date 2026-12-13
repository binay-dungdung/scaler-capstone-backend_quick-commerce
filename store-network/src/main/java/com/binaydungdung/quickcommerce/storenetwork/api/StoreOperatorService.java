package com.binaydungdung.quickcommerce.storenetwork.api;

import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;

import java.util.List;

/**
 * Which stores each store operator runs. Platform admins put operators in stores; an operator sees and changes the
 * stock and orders of those stores only. Taking the STORE_OPERATOR role from an account takes all its stores too.
 */
public interface StoreOperatorService {

    /**
     * Lets the account run the store. The account must have the STORE_OPERATOR role; assigning an operator who already
     * runs the store changes nothing and answers with the first assignment.
     */
    Result<StoreOperatorDetails, AssignOperatorFailure> assignOperator(StoreId storeId, AccountId accountId,
                                                                       AccountId assignedBy);

    /** Returns false when the account was not running the store. */
    boolean removeOperator(StoreId storeId, AccountId accountId);

    /** The store's operators, the earliest assigned first. */
    List<StoreOperatorDetails> listOperators(StoreId storeId);

    /** The stores the account runs, the earliest assigned first. */
    List<DarkStoreDetails> listStoresRunBy(AccountId accountId);

    /** True for a platform admin, and for an operator assigned to the store. */
    boolean runsStore(StoreStaff staff, StoreId storeId);
}
