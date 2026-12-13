package com.binaydungdung.quickcommerce.catalog.dtos;

import com.binaydungdung.quickcommerce.catalog.api.TopCategory;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;
import java.util.UUID;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

public record CategoriesResponse(
        @Schema(requiredMode = REQUIRED, description = "Top-level categories, sorted by name")
        List<TopCategoryResponse> categories
) {

    public record TopCategoryResponse(
            @Schema(requiredMode = REQUIRED) UUID id,
            @Schema(requiredMode = REQUIRED) String name,
            @Schema(requiredMode = REQUIRED, description = "Sorted by name; empty when there are none")
            List<CategoryResponse> subcategories
    ) {

        public static TopCategoryResponse of(TopCategory category) {
            return new TopCategoryResponse(category.id().value(), category.name(),
                    category.subcategories().stream().map(CategoryResponse::of).toList());
        }
    }

    public static CategoriesResponse of(List<TopCategory> categories) {
        return new CategoriesResponse(categories.stream().map(TopCategoryResponse::of).toList());
    }
}