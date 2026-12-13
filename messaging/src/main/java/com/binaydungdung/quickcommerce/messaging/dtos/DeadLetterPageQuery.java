package com.binaydungdung.quickcommerce.messaging.dtos;

import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

/** Query parameters of a page. Both are optional; a non-numeric or out-of-range value gets 400 VALIDATION_FAILED. */
public record DeadLetterPageQuery(
        @Parameter(description = "Counting from 0; 0 when left out", example = "0")
        @Min(0) @Max(MAX_PAGE) Integer page,
        @Parameter(description = "Messages per page; 20 when left out", example = "20")
        @Min(1) @Max(MAX_SIZE) Integer size
) {

    static final int MAX_PAGE = 1000;
    static final int MAX_SIZE = 50;
    static final int DEFAULT_SIZE = 20;

    public int pageOrFirst() {
        return page == null ? 0 : page;
    }

    public int sizeOrDefault() {
        return size == null ? DEFAULT_SIZE : size;
    }
}
