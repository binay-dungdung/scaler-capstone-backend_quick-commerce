package com.binaydungdung.quickcommerce.inventory.dtos;

import com.binaydungdung.quickcommerce.catalog.api.ProductId;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.inventory.api.WriteOffReason;
import com.binaydungdung.quickcommerce.inventory.api.WriteOffStockCommand;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

public record WriteOffStockRequest(
        @Schema(requiredMode = REQUIRED)
        @NotNull UUID storeId,
        @Schema(requiredMode = REQUIRED)
        @NotNull UUID productId,
        @Schema(requiredMode = REQUIRED, example = "2", description = "Units to take out of stock")
        @NotNull @Min(1) @Max(WriteOffStockCommand.MAX_QUANTITY) Integer quantity,
        @Schema(requiredMode = REQUIRED, example = "DAMAGED")
        @NotNull WriteOffReason reason
) {

    public WriteOffStockCommand toCommand(AccountId recordedBy) {
        return new WriteOffStockCommand(new StoreId(storeId), new ProductId(productId), quantity, reason, recordedBy);
    }
}