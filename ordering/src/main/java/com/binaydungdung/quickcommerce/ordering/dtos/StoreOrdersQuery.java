package com.binaydungdung.quickcommerce.ordering.dtos;

import com.binaydungdung.quickcommerce.ordering.api.OrderStatus;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

/** Both are required; a missing or invalid value gets 400 VALIDATION_FAILED. */
public record StoreOrdersQuery(
        @Parameter(required = true) @NotNull UUID storeId,
        @Parameter(required = true, example = "CONFIRMED") @NotNull OrderStatus status
) {
}