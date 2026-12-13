package com.binaydungdung.quickcommerce.search.dtos;

import com.binaydungdung.quickcommerce.search.api.ProductSearchPage;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

public record ProductSearchResponse(
        @Schema(requiredMode = REQUIRED) List<FoundProductResponse> products,
        @Schema(requiredMode = REQUIRED, description = "Counting from 0") int page,
        @Schema(requiredMode = REQUIRED) int size,
        @Schema(requiredMode = REQUIRED, description = "True if the next page has products") boolean hasMore
) {

    public static ProductSearchResponse of(ProductSearchPage page) {
        return new ProductSearchResponse(page.products().stream().map(FoundProductResponse::of).toList(),
                page.page(), page.size(), page.hasMore());
    }
}
