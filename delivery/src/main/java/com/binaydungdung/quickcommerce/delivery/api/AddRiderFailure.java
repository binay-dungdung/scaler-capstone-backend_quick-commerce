package com.binaydungdung.quickcommerce.delivery.api;

import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;

public sealed interface AddRiderFailure {

    record StoreNotFound(StoreId storeId) implements AddRiderFailure {
    }

    /** The account does not have the RIDER role. */
    record NotARider(AccountId accountId) implements AddRiderFailure {
    }

    /** The rider works out of another store; they have to be taken out of it first. */
    record AtAnotherStore(AccountId accountId, StoreId storeId) implements AddRiderFailure {
    }
}
