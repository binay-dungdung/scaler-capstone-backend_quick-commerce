package com.binaydungdung.quickcommerce.catalog.dtos;

import com.binaydungdung.quickcommerce.catalog.api.ProductPage;
import com.binaydungdung.quickcommerce.catalog.api.ProductSummary;
import com.binaydungdung.quickcommerce.shared.web.MoneyResponse;
import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;
import java.util.UUID;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

public record ProductPageResponse(
        @Schema(requiredMode = REQUIRED) List<Item> products,
        @Schema(requiredMode = REQUIRED, description = "Counting from 0") int page,
        @Schema(requiredMode = REQUIRED) int size,
        @Schema(requiredMode = REQUIRED, description = "True if the next page has products") boolean hasMore
) {

    /** Brand is left out when the product has none. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Item(
            @Schema(requiredMode = REQUIRED) UUID id,
            @Schema(requiredMode = REQUIRED) String name,
            String brand,
            @Schema(requiredMode = REQUIRED, example = "500 ml") String packSize,
            @Schema(requiredMode = REQUIRED) MoneyResponse mrp,
            @Schema(requiredMode = REQUIRED) MoneyResponse price
    ) {

        public static Item of(ProductSummary product) {
            return new Item(product.id().value(), product.name(), product.brand(), product.packSize(),
                    MoneyResponse.of(product.mrp()), MoneyResponse.of(product.price()));
        }
    }

    public static ProductPageResponse of(ProductPage page) {
        return new ProductPageResponse(page.products().stream().map(Item::of).toList(), page.page(), page.size(),
                page.hasMore());
    }
}