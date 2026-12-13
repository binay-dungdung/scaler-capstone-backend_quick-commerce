package com.binaydungdung.quickcommerce.search.dtos;

import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.UUID;

/** Query parameters of search-box suggestions. A missing or invalid value gets 400 VALIDATION_FAILED. */
public record SuggestQuery(
        @Parameter(required = true, description = "What the customer has typed so far", example = "amul g")
        @NotBlank @Size(max = SearchQuery.MAX_TEXT_LENGTH) String q,
        @Parameter(description = "The customer's store; its in-stock products come first")
        UUID storeId,
        @Parameter(description = "How many suggestions; 8 when left out", example = "8")
        @Min(1) @Max(SuggestQuery.MAX_SIZE) Integer size
) {

    static final int MAX_SIZE = 20;
    static final int DEFAULT_SIZE = 8;

    public int limit() {
        return size == null ? DEFAULT_SIZE : size;
    }

    public StoreId store() {
        return storeId == null ? null : new StoreId(storeId);
    }
}
