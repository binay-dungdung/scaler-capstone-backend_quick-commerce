package com.binaydungdung.quickcommerce.delivery.api;

import com.binaydungdung.quickcommerce.identity.api.account.AccountId;

public sealed interface EndShiftFailure {

    /** The account has not been added to a store as a rider. */
    record NotARider(AccountId accountId) implements EndShiftFailure {
    }

    /** The rider carries an order; they end the shift after delivering it. */
    record OnDelivery(AccountId accountId) implements EndShiftFailure {
    }
}
