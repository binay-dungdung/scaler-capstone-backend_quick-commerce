package com.binaydungdung.quickcommerce.inventory.dtos;

import com.binaydungdung.quickcommerce.catalog.api.Paging;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

/**
 * Query parameters of a list of stock movements. storeId and productId are required; page and size are optional. A
 * missing, invalid or out-of-range value gets 400 VALIDATION_FAILED.
 */
public record MovementsQuery(
        @Parameter(required = true)
        @NotNull UUID storeId,
        @Parameter(required = true)
        @NotNull UUID productId,
        @Parameter(description = "Counting from 0; 0 when left out", example = "0")
        @Min(0) @Max(Paging.MAX_PAGE) Integer page,
        @Parameter(description = "Movements per page; 20 when left out", example = "20")
        @Min(1) @Max(Paging.MAX_SIZE) Integer size
) {

    static final int DEFAULT_SIZE = 20;

    public Paging toPaging() {
        return new Paging(page == null ? 0 : page, size == null ? DEFAULT_SIZE : size);
    }
}
