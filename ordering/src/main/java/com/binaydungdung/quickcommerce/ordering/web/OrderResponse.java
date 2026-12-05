package com.binaydungdung.quickcommerce.ordering.web;

import com.binaydungdung.quickcommerce.ordering.api.OrderDetails;
import com.binaydungdung.quickcommerce.ordering.api.OrderItemDetails;
import com.binaydungdung.quickcommerce.ordering.api.OrderStatus;
import com.binaydungdung.quickcommerce.ordering.api.OrderStatusChange;
import com.binaydungdung.quickcommerce.ordering.api.PaymentMethod;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

public record OrderResponse(
        @Schema(requiredMode = REQUIRED) UUID id,
        @Schema(requiredMode = REQUIRED) UUID storeId,
        @Schema(requiredMode = REQUIRED) OrderStatus status,
        @Schema(requiredMode = REQUIRED, description = "With the names and prices they had at checkout")
        List<Item> items,
        @Schema(requiredMode = REQUIRED) MoneyResponse total,
        @Schema(requiredMode = REQUIRED) PaymentMethod paymentMethod,
        @Schema(requiredMode = REQUIRED) AddressResponse deliveryAddress,
        @Schema(requiredMode = REQUIRED) Instant placedAt,
        @Schema(requiredMode = REQUIRED, description = "Every status the order had, oldest first")
        List<StatusChange> history
) {

    public record Item(
            @Schema(requiredMode = REQUIRED) UUID productId,
            @Schema(requiredMode = REQUIRED, example = "Amul Taaza Toned Milk") String name,
            @Schema(requiredMode = REQUIRED, example = "500 ml") String packSize,
            @Schema(requiredMode = REQUIRED, example = "2") int quantity,
            @Schema(requiredMode = REQUIRED) MoneyResponse price,
            @Schema(requiredMode = REQUIRED) MoneyResponse lineTotal
    ) {

        static Item of(OrderItemDetails item) {
            return new Item(item.productId().value(), item.name(), item.packSize(), item.quantity(),
                    MoneyResponse.of(item.price()), MoneyResponse.of(item.lineTotal()));
        }
    }

    public record StatusChange(
            @Schema(requiredMode = REQUIRED) OrderStatus status,
            @Schema(requiredMode = REQUIRED) Instant changedAt
    ) {

        static StatusChange of(OrderStatusChange change) {
            return new StatusChange(change.status(), change.changedAt());
        }
    }

    static OrderResponse of(OrderDetails order) {
        return new OrderResponse(order.id().value(), order.storeId().value(), order.status(),
                order.items().stream().map(Item::of).toList(), MoneyResponse.of(order.total()),
                order.paymentMethod(), AddressResponse.of(order.deliveryAddress()), order.placedAt(),
                order.history().stream().map(StatusChange::of).toList());
    }
}