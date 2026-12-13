package com.binaydungdung.quickcommerce.ordering.dtos;

import com.binaydungdung.quickcommerce.ordering.api.CheckoutDetails;
import com.binaydungdung.quickcommerce.ordering.api.CheckoutItemDetails;
import com.binaydungdung.quickcommerce.shared.web.MoneyResponse;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

public record CheckoutResponse(
        @Schema(requiredMode = REQUIRED, description = "Send it to place the order") UUID id,
        @Schema(requiredMode = REQUIRED) UUID storeId,
        @Schema(requiredMode = REQUIRED) List<Item> items,
        @Schema(requiredMode = REQUIRED, description = "What the order will cost") MoneyResponse total,
        @Schema(requiredMode = REQUIRED, description = "Some item's price changed since it was put in the cart")
        boolean pricesChanged,
        @Schema(requiredMode = REQUIRED) AddressResponse deliveryAddress,
        @Schema(requiredMode = REQUIRED, description = "The order must be placed before this time")
        Instant expiresAt,
        @Schema(description = "About how many minutes the order would take to arrive if placed now; absent when no "
            + "estimate can be made", example = "14")
        Long estimatedDeliveryMinutes
) {

    public record Item(
            @Schema(requiredMode = REQUIRED) UUID productId,
            @Schema(requiredMode = REQUIRED, example = "Amul Taaza Toned Milk") String name,
            @Schema(requiredMode = REQUIRED, example = "500 ml") String packSize,
            @Schema(requiredMode = REQUIRED, example = "2") int quantity,
            @Schema(requiredMode = REQUIRED, description = "Today's price, the one the order will have")
            MoneyResponse price,
            @Schema(requiredMode = REQUIRED) MoneyResponse lineTotal,
            @Schema(requiredMode = REQUIRED, description = "The price differs from the one in the cart")
            boolean priceChanged
    ) {

        public static Item of(CheckoutItemDetails item) {
            return new Item(item.productId().value(), item.name(), item.packSize(), item.quantity(),
                    MoneyResponse.of(item.price()), MoneyResponse.of(item.lineTotal()), item.priceChanged());
        }
    }

    public static CheckoutResponse of(CheckoutDetails checkout) {
        return new CheckoutResponse(checkout.id().value(), checkout.storeId().value(),
                checkout.items().stream().map(Item::of).toList(), MoneyResponse.of(checkout.total()),
                checkout.pricesChanged(), AddressResponse.of(checkout.deliveryAddress()), checkout.expiresAt(),
                checkout.estimatedDeliveryTime() == null ? null : checkout.estimatedDeliveryTime().toMinutes());
    }
}