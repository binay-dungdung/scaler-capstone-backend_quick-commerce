package com.binaydungdung.quickcommerce.inventory.dtos;

import com.binaydungdung.quickcommerce.inventory.api.Availability;
import com.binaydungdung.quickcommerce.inventory.api.ProductAvailability;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;
import java.util.UUID;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

public record AvailabilityResponse(
        @Schema(requiredMode = REQUIRED) UUID storeId,
        @Schema(requiredMode = REQUIRED) List<ProductAvailabilityResponse> products
) {

    public static AvailabilityResponse of(StoreId storeId, List<ProductAvailability> products) {
        return new AvailabilityResponse(storeId.value(), products.stream()
                .map(product -> new ProductAvailabilityResponse(product.productId().value(), product.availability()))
                .toList());
    }

    public record ProductAvailabilityResponse(
            @Schema(requiredMode = REQUIRED) UUID productId,
            @Schema(requiredMode = REQUIRED) Availability availability
    ) {
    }
}