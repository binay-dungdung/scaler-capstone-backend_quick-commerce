package com.binaydungdung.quickcommerce.catalog.dtos;

import com.binaydungdung.quickcommerce.catalog.api.ProductDetails;
import com.binaydungdung.quickcommerce.shared.web.MoneyResponse;
import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.UUID;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

/** Brand and description are left out when the product has none. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ProductResponse(
        @Schema(requiredMode = REQUIRED) UUID id,
        @Schema(requiredMode = REQUIRED) String name,
        String brand,
        String description,
        @Schema(requiredMode = REQUIRED, example = "500 ml") String packSize,
        @Schema(requiredMode = REQUIRED) UUID categoryId,
        @Schema(requiredMode = REQUIRED) MoneyResponse mrp,
        @Schema(requiredMode = REQUIRED) MoneyResponse price,
        @Schema(requiredMode = REQUIRED, description = "Most units of this product in one order") int maxPerOrder,
        @Schema(requiredMode = REQUIRED) Instant createdAt
) {

    public static ProductResponse of(ProductDetails product) {
        return new ProductResponse(product.id().value(), product.name(), product.brand(), product.description(),
                product.packSize(), product.categoryId().value(), MoneyResponse.of(product.mrp()),
                MoneyResponse.of(product.price()), product.maxPerOrder(), product.createdAt());
    }
}