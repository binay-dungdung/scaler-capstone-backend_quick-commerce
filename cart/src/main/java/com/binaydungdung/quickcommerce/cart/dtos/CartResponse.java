package com.binaydungdung.quickcommerce.cart.dtos;

import com.binaydungdung.quickcommerce.cart.api.CartDetails;
import com.binaydungdung.quickcommerce.shared.web.MoneyResponse;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;
import java.util.UUID;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

public record CartResponse(
        @Schema(nullable = true, description = "Null when the customer has no cart") UUID storeId,
        @Schema(requiredMode = REQUIRED) List<CartItemResponse> items,
        @Schema(requiredMode = REQUIRED, description = "Today's prices of the items that can be bought now")
        MoneyResponse total,
        @Schema(requiredMode = REQUIRED, description = "Some item's price changed since the customer set it")
        boolean pricesChanged,
        @Schema(requiredMode = REQUIRED, description = "Some item is out of stock or no longer sold")
        boolean hasUnavailableItems
) {

    public static CartResponse of(CartDetails cart) {
        return new CartResponse(cart.storeId() == null ? null : cart.storeId().value(),
                cart.items().stream().map(CartItemResponse::of).toList(), MoneyResponse.of(cart.total()),
                cart.pricesChanged(), cart.hasUnavailableItems());
    }
}