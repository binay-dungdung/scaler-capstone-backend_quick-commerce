package com.binaydungdung.quickcommerce.delivery.api;

import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;

import java.time.Instant;

/** A rider, the store they work out of, and who put them there. */
public record RiderDetails(AccountId accountId, StoreId storeId, RiderStatus status, Instant statusChangedAt,
                           AccountId addedBy, Instant addedAt) {
}
