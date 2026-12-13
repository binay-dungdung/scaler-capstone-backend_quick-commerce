package com.binaydungdung.quickcommerce.payment.api;

import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.shared.domain.money.Money;

import java.util.Objects;
import java.util.UUID;

/** An order has at most one payment, so sending the same command again gives the same payment. */
public record StartPaymentCommand(UUID orderId, AccountId accountId, Money amount) {

    public StartPaymentCommand {
        Objects.requireNonNull(orderId, "orderId must not be null");
        Objects.requireNonNull(accountId, "accountId must not be null");
        Objects.requireNonNull(amount, "amount must not be null");
        if (amount.amount().signum() <= 0) {
            throw new IllegalArgumentException("amount must be more than zero, was " + amount.amount());
        }
    }
}