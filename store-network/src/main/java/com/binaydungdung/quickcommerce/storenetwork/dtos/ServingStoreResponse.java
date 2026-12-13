package com.binaydungdung.quickcommerce.storenetwork.dtos;

import com.binaydungdung.quickcommerce.storenetwork.api.ServiceabilityFailure;
import com.binaydungdung.quickcommerce.storenetwork.api.ServingStore;
import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.UUID;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

/**
 * Not being served is a normal answer for a location, not an error, so every outcome is a 200 with this body. Fields
 * that do not apply to an outcome are left out.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ServingStoreResponse(
        @Schema(requiredMode = REQUIRED, description = "True if a store delivers to the location now")
        boolean serviceable,
        @Schema(description = "Only when not serviceable", allowableValues = {"NOT_SERVICEABLE", "STORE_CLOSED"})
        String reason,
        @Schema(description = "The serving store, or with STORE_CLOSED the store that opens first")
        UUID storeId,
        @Schema(description = "With storeId")
        String storeName,
        @Schema(description = "Only when serviceable: straight-line distance from the store")
        Integer distanceMeters,
        @Schema(description = "Only with STORE_CLOSED: when the store opens, within the next seven days")
        Instant opensAt
) {

    public static ServingStoreResponse of(ServingStore store) {
        return new ServingStoreResponse(true, null, store.storeId().value(), store.storeName(),
                store.distanceMeters(), null);
    }

    public static ServingStoreResponse of(ServiceabilityFailure failure) {
        if (failure instanceof ServiceabilityFailure.NotServiceable) {
            return new ServingStoreResponse(false, "NOT_SERVICEABLE", null, null, null, null);
        }
        if (failure instanceof ServiceabilityFailure.StoreClosed closed) {
            return new ServingStoreResponse(false, "STORE_CLOSED", closed.storeId().value(), closed.storeName(),
                    null, closed.opensAt());
        }
        throw new IllegalStateException("No response defined for " + failure.getClass().getName());
    }
}