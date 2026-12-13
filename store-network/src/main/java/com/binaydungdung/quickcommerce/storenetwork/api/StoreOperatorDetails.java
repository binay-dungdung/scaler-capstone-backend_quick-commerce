package com.binaydungdung.quickcommerce.storenetwork.api;

import com.binaydungdung.quickcommerce.identity.api.account.AccountId;

import java.time.Instant;

public record StoreOperatorDetails(StoreId storeId, AccountId accountId, AccountId assignedBy, Instant assignedAt) {
}
