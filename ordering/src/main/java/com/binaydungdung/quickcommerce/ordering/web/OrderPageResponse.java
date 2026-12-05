package com.binaydungdung.quickcommerce.ordering.web;

import com.binaydungdung.quickcommerce.ordering.api.OrderPage;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

public record OrderPageResponse(
        @Schema(requiredMode = REQUIRED) List<OrderResponse> orders,
        @Schema(requiredMode = REQUIRED, description = "Counting from 0") int page,
        @Schema(requiredMode = REQUIRED) int size,
        @Schema(requiredMode = REQUIRED, description = "True if the next page has orders") boolean hasMore
) {

    static OrderPageResponse of(OrderPage page) {
        return new OrderPageResponse(page.orders().stream().map(OrderResponse::of).toList(), page.page(),
                page.size(), page.hasMore());
    }
}