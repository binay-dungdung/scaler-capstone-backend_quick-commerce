package com.binaydungdung.quickcommerce.ordering.api;

import com.binaydungdung.quickcommerce.identity.api.account.AccountId;

import java.util.Objects;

/** A checkout becomes at most one order, so sending the same command again gives the same order. */
public record PlaceOrderCommand(AccountId accountId, CheckoutId checkoutId, PaymentMethod paymentMethod) {

    public PlaceOrderCommand {
        Objects.requireNonNull(accountId, "accountId must not be null");
        Objects.requireNonNull(checkoutId, "checkoutId must not be null");
        Objects.requireNonNull(paymentMethod, "paymentMethod must not be null");
    }
}