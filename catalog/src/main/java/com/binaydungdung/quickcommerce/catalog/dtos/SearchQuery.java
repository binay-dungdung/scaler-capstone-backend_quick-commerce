package com.binaydungdung.quickcommerce.catalog.dtos;

import com.binaydungdung.quickcommerce.catalog.api.Paging;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Query parameters of a product search. A missing or invalid value gets 400 VALIDATION_FAILED. */
public record SearchQuery(
        @Parameter(required = true, description = "Words the product name or brand starts with", example = "amul milk")
        @NotBlank @Size(max = 100) String q,
        @Parameter(description = "Counting from 0; 0 when left out", example = "0")
        @Min(0) @Max(Paging.MAX_PAGE) Integer page,
        @Parameter(description = "Products per page; 20 when left out", example = "20")
        @Min(1) @Max(Paging.MAX_SIZE) Integer size
) {

    public Paging toPaging() {
        return new PageQuery(page, size).toPaging();
    }
}