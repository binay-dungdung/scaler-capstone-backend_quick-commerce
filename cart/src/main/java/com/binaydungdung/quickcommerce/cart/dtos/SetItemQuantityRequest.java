package com.binaydungdung.quickcommerce.cart.dtos;

import com.binaydungdung.quickcommerce.cart.api.SetItemQuantityCommand;
import com.binaydungdung.quickcommerce.catalog.api.ProductId;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

/** There is no account id here: the cart is always the caller's own, taken from the access token. */
public record SetItemQuantityRequest(
        @Schema(requiredMode = REQUIRED, description = "The store that delivers to the customer now")
        @NotNull UUID storeId,
        @Schema(requiredMode = REQUIRED, example = "2", description = "The new quantity, not an amount to add")
        @NotNull @Min(1) @Max(SetItemQuantityCommand.MAX_QUANTITY) Integer quantity
) {

    public SetItemQuantityCommand toCommand(AccountId accountId, UUID productId) {
        return new SetItemQuantityCommand(accountId, new StoreId(storeId), new ProductId(productId), quantity);
    }
}