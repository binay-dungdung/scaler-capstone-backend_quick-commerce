package com.binaydungdung.quickcommerce.storenetwork.api;

import com.binaydungdung.quickcommerce.identity.api.account.AccountId;

public sealed interface AssignOperatorFailure {

    record StoreNotFound(StoreId storeId) implements AssignOperatorFailure {
    }

    /** There is no account with this id, or it does not have the STORE_OPERATOR role. */
    record NotAStoreOperator(AccountId accountId) implements AssignOperatorFailure {
    }
}
