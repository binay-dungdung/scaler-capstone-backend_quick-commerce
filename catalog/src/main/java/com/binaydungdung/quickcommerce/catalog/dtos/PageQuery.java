package com.binaydungdung.quickcommerce.catalog.dtos;

import com.binaydungdung.quickcommerce.catalog.api.Paging;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

/** Query parameters of a page. Both are optional; a non-numeric or out-of-range value gets 400 VALIDATION_FAILED. */
public record PageQuery(
        @Parameter(description = "Counting from 0; 0 when left out", example = "0")
        @Min(0) @Max(Paging.MAX_PAGE) Integer page,
        @Parameter(description = "Products per page; 20 when left out", example = "20")
        @Min(1) @Max(Paging.MAX_SIZE) Integer size
) {

    static final int DEFAULT_SIZE = 20;

    public Paging toPaging() {
        return new Paging(page == null ? 0 : page, size == null ? DEFAULT_SIZE : size);
    }
}