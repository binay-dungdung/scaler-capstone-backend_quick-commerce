package com.binaydungdung.quickcommerce.inventory.dtos;

import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.UUID;

/** Product ids are comma-separated, or the parameter is repeated. A missing or invalid value gets 400. */
public record AvailabilityQuery(
        @Parameter(required = true, description = "Up to 50 product ids")
        @NotEmpty @Size(max = AvailabilityQuery.MAX_PRODUCTS) List<@NotNull UUID> productIds
) {

    static final int MAX_PRODUCTS = 50;
}