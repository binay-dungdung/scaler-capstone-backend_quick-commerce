package com.binaydungdung.quickcommerce.ordering.dtos;

import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.ordering.api.CheckoutId;
import com.binaydungdung.quickcommerce.ordering.api.PaymentMethod;
import com.binaydungdung.quickcommerce.ordering.api.PlaceOrderCommand;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

public record PlaceOrderRequest(
        @Schema(requiredMode = REQUIRED, description = "The id the checkout answered with")
        @NotNull UUID checkoutId,
        @Schema(requiredMode = REQUIRED, description = "ONLINE orders wait for their payment before the store starts "
                + "them") @NotNull PaymentMethod paymentMethod
) {

    public PlaceOrderCommand toCommand(AccountId accountId) {
        return new PlaceOrderCommand(accountId, new CheckoutId(checkoutId), paymentMethod);
    }
}