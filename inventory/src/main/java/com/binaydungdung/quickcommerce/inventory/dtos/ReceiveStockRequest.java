package com.binaydungdung.quickcommerce.inventory.dtos;

import com.binaydungdung.quickcommerce.catalog.api.ProductId;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.inventory.api.ReceiveStockCommand;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

public record ReceiveStockRequest(
        @Schema(requiredMode = REQUIRED)
        @NotNull UUID storeId,
        @Schema(requiredMode = REQUIRED)
        @NotNull UUID productId,
        @Schema(requiredMode = REQUIRED, example = "24", description = "Units that arrived")
        @NotNull @Min(1) @Max(ReceiveStockCommand.MAX_QUANTITY) Integer quantity
) {

    public ReceiveStockCommand toCommand(AccountId recordedBy) {
        return new ReceiveStockCommand(new StoreId(storeId), new ProductId(productId), quantity, recordedBy);
    }
}