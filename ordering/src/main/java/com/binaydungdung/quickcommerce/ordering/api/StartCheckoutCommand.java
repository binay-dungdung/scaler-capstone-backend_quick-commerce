package com.binaydungdung.quickcommerce.ordering.api;

import com.binaydungdung.quickcommerce.identity.api.account.AccountId;

import java.util.Objects;

/** Checks out the customer's whole cart, to be delivered to the address. */
public record StartCheckoutCommand(AccountId accountId, DeliveryAddress deliveryAddress) {

    public StartCheckoutCommand {
        Objects.requireNonNull(accountId, "accountId must not be null");
        Objects.requireNonNull(deliveryAddress, "deliveryAddress must not be null");
    }
}