package com.binaydungdung.quickcommerce.storenetwork.dtos;

import com.binaydungdung.quickcommerce.storenetwork.api.StoreOperatorDetails;

import java.time.Instant;
import java.util.UUID;

public record StoreOperatorResponse(UUID storeId, UUID accountId, UUID assignedBy, Instant assignedAt) {

    public static StoreOperatorResponse of(StoreOperatorDetails operator) {
        return new StoreOperatorResponse(operator.storeId().value(), operator.accountId().value(),
                operator.assignedBy().value(), operator.assignedAt());
    }
}
