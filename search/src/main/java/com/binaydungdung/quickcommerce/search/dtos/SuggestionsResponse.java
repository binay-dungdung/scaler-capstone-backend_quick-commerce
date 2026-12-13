package com.binaydungdung.quickcommerce.search.dtos;

import com.binaydungdung.quickcommerce.search.api.FoundProduct;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

public record SuggestionsResponse(@Schema(requiredMode = REQUIRED) List<FoundProductResponse> products) {

    public static SuggestionsResponse of(List<FoundProduct> products) {
        return new SuggestionsResponse(products.stream().map(FoundProductResponse::of).toList());
    }
}
