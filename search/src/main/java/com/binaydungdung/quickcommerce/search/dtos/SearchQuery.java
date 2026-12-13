package com.binaydungdung.quickcommerce.search.dtos;

import com.binaydungdung.quickcommerce.catalog.api.Paging;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.UUID;

/** Query parameters of a product search. A missing or invalid value gets 400 VALIDATION_FAILED. */
public record SearchQuery(
        @Parameter(required = true, description = "What the customer typed", example = "amul mlik")
        @NotBlank @Size(max = SearchQuery.MAX_TEXT_LENGTH) String q,
        @Parameter(description = "The customer's store, from /api/v1/stores/serving; its in-stock products come first")
        UUID storeId,
        @Parameter(description = "Counting from 0; 0 when left out", example = "0")
        @Min(0) @Max(Paging.MAX_PAGE) Integer page,
        @Parameter(description = "Products per page; 20 when left out", example = "20")
        @Min(1) @Max(Paging.MAX_SIZE) Integer size
) {

    public static final int MAX_TEXT_LENGTH = 100;
    static final int DEFAULT_SIZE = 20;

    public Paging toPaging() {
        return new Paging(page == null ? 0 : page, size == null ? DEFAULT_SIZE : size);
    }

    public StoreId store() {
        return storeId == null ? null : new StoreId(storeId);
    }
}
