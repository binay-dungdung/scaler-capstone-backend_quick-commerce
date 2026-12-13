package com.binaydungdung.quickcommerce.delivery.dtos;

import com.binaydungdung.quickcommerce.delivery.api.ServingStoreEstimate;
import com.binaydungdung.quickcommerce.storenetwork.api.ServiceabilityFailure;
import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.UUID;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

/**
 * Like the serving store's answer, every outcome is a 200 with this body, and fields that do not apply to an outcome
 * are left out.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record DeliveryEstimateResponse(
        @Schema(requiredMode = REQUIRED, description = "True if a store delivers to the location now")
        boolean serviceable,
        @Schema(description = "Only when not serviceable", allowableValues = {"NOT_SERVICEABLE", "STORE_CLOSED"})
        String reason,
        @Schema(description = "The serving store, or with STORE_CLOSED the store that opens first")
        UUID storeId,
        @Schema(description = "With storeId")
        String storeName,
        @Schema(description = "Only when serviceable: about how many minutes an order placed now would take",
            example = "14")
        Long estimatedDeliveryMinutes,
        @Schema(description = "Only when serviceable: true while the store takes no checkouts because it has more "
            + "orders than it can deliver soon")
        Boolean storeBusy,
        @Schema(description = "Only with STORE_CLOSED: when the store opens, within the next seven days")
        Instant opensAt
) {

    public static DeliveryEstimateResponse of(ServingStoreEstimate estimate) {
        return new DeliveryEstimateResponse(true, null, estimate.storeId().value(), estimate.storeName(),
                estimate.deliveryTime().toMinutes(), estimate.storeBusy(), null);
    }

    public static DeliveryEstimateResponse of(ServiceabilityFailure failure) {
        if (failure instanceof ServiceabilityFailure.NotServiceable) {
            return new DeliveryEstimateResponse(false, "NOT_SERVICEABLE", null, null, null, null, null);
        }
        if (failure instanceof ServiceabilityFailure.StoreClosed closed) {
            return new DeliveryEstimateResponse(false, "STORE_CLOSED", closed.storeId().value(), closed.storeName(),
                    null, null, closed.opensAt());
        }
        throw new IllegalStateException("No response defined for " + failure.getClass().getName());
    }
}
