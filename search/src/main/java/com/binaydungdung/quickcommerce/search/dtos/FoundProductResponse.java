package com.binaydungdung.quickcommerce.search.dtos;

import com.binaydungdung.quickcommerce.search.api.FoundProduct;
import com.binaydungdung.quickcommerce.shared.web.MoneyResponse;
import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.UUID;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

/** Brand is left out when the product has none, and inStock when no store was given. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record FoundProductResponse(
        @Schema(requiredMode = REQUIRED) UUID id,
        @Schema(requiredMode = REQUIRED) String name,
        String brand,
        @Schema(requiredMode = REQUIRED, example = "500 ml") String packSize,
        @Schema(requiredMode = REQUIRED) MoneyResponse mrp,
        @Schema(requiredMode = REQUIRED) MoneyResponse price,
        @Schema(description = "Whether the given store has units available") Boolean inStock
) {

    public static FoundProductResponse of(FoundProduct product) {
        return new FoundProductResponse(product.id().value(), product.name(), product.brand(), product.packSize(),
                MoneyResponse.of(product.mrp()), MoneyResponse.of(product.price()), product.inStock());
    }
}
