package com.binaydungdung.quickcommerce.cart.dtos;

import com.binaydungdung.quickcommerce.cart.api.CartItemDetails;
import com.binaydungdung.quickcommerce.cart.api.ItemAvailability;
import com.binaydungdung.quickcommerce.shared.web.MoneyResponse;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.UUID;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

public record CartItemResponse(
        @Schema(requiredMode = REQUIRED) UUID productId,
        @Schema(requiredMode = REQUIRED, example = "Amul Taaza Toned Milk") String name,
        @Schema(requiredMode = REQUIRED, example = "500 ml") String packSize,
        @Schema(requiredMode = REQUIRED, example = "2") int quantity,
        @Schema(nullable = true, description = "Null when the product is no longer sold") Integer maxPerOrder,
        @Schema(nullable = true, description = "Today's price. Null when the product is no longer sold")
        MoneyResponse price,
        @Schema(requiredMode = REQUIRED, description = "The price when the customer last set this item")
        MoneyResponse priceWhenAdded,
        @Schema(nullable = true, description = "price times quantity. Null when the product is no longer sold")
        MoneyResponse lineTotal,
        @Schema(requiredMode = REQUIRED) ItemAvailability availability
) {

    public static CartItemResponse of(CartItemDetails item) {
        return new CartItemResponse(item.productId().value(), item.name(), item.packSize(), item.quantity(),
                item.maxPerOrder(), MoneyResponse.ofNullable(item.price()), MoneyResponse.of(item.priceWhenAdded()),
                MoneyResponse.ofNullable(item.lineTotal()), item.availability());
    }
}