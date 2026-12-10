package com.binaydungdung.quickcommerce.ordering.web;

import com.binaydungdung.quickcommerce.ordering.api.OrderDetails;
import com.binaydungdung.quickcommerce.ordering.api.OrderPage;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;
import java.util.function.Function;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

public record OrderPageResponse(
        @Schema(requiredMode = REQUIRED) List<OrderResponse> orders,
        @Schema(requiredMode = REQUIRED, description = "Counting from 0") int page,
        @Schema(requiredMode = REQUIRED) int size,
        @Schema(requiredMode = REQUIRED, description = "True if the next page has orders") boolean hasMore
) {

    static OrderPageResponse forCustomer(OrderPage page) {
        return of(page, OrderResponse::forCustomerList);
    }

    static OrderPageResponse forStaff(OrderPage page) {
        return of(page, OrderResponse::forStaff);
    }

    private static OrderPageResponse of(OrderPage page, Function<OrderDetails, OrderResponse> order) {
        return new OrderPageResponse(page.orders().stream().map(order).toList(), page.page(), page.size(),
                page.hasMore());
    }
}