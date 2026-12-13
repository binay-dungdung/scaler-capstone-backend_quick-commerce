package com.binaydungdung.quickcommerce.delivery.dtos;

import com.binaydungdung.quickcommerce.delivery.api.RiderDetails;
import com.binaydungdung.quickcommerce.delivery.api.RiderStatus;

import java.time.Instant;
import java.util.UUID;

public record RiderResponse(UUID accountId, UUID storeId, RiderStatus status, Instant statusChangedAt,
                            UUID addedBy, Instant addedAt) {

    public static RiderResponse of(RiderDetails rider) {
        return new RiderResponse(rider.accountId().value(), rider.storeId().value(), rider.status(),
                rider.statusChangedAt(), rider.addedBy().value(), rider.addedAt());
    }
}
