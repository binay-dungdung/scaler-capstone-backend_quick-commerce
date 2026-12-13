package com.binaydungdung.quickcommerce.inventory.dtos;

import com.binaydungdung.quickcommerce.inventory.api.StockLevel;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.UUID;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

public record StockLevelResponse(
        @Schema(requiredMode = REQUIRED) UUID storeId,
        @Schema(requiredMode = REQUIRED) UUID productId,
        @Schema(requiredMode = REQUIRED, description = "Units on the store's shelves") int onHand,
        @Schema(requiredMode = REQUIRED, description = "Units held for orders not picked yet") int reserved,
        @Schema(requiredMode = REQUIRED, description = "Units that can still be sold: onHand - reserved")
        int available
) {

    public static StockLevelResponse of(StockLevel level) {
        return new StockLevelResponse(level.storeId().value(), level.productId().value(), level.onHand(),
                level.reserved(), level.available());
    }
}