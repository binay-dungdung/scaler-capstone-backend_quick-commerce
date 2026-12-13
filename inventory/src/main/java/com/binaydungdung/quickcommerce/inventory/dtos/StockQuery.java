package com.binaydungdung.quickcommerce.inventory.dtos;

import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

/** Query parameters of a stock lookup. A missing or invalid value gets 400 VALIDATION_FAILED. */
public record StockQuery(
        @Parameter(required = true)
        @NotNull UUID storeId,
        @Parameter(required = true)
        @NotNull UUID productId
) {
}