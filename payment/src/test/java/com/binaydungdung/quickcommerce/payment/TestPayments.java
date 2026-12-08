package com.binaydungdung.quickcommerce.payment;

import com.binaydungdung.quickcommerce.identity.api.AccountId;
import com.binaydungdung.quickcommerce.payment.api.StartPaymentCommand;
import com.binaydungdung.quickcommerce.shareddomain.money.Money;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Values shared by the payment tests. */
public final class TestPayments {

    public static final Instant NOW = Instant.parse("2026-12-06T04:30:00Z");
    public static final String WEBHOOK_SECRET = "test-webhook-secret-of-at-least-32-chars";
    public static final String RAZORPAY_WEBHOOK_SECRET = "test-razorpay-webhook-secret-32-chars-long";
    public static final String STRIPE_WEBHOOK_SECRET = "whsec_test-stripe-webhook-secret-32-chars";

    private TestPayments() {
    }

    public static AccountId newAccountId() {
        return new AccountId(UUID.randomUUID());
    }

    public static Money rupees(String amount) {
        return Money.inr(new BigDecimal(amount));
    }

    /** A new order's payment for the amount, by a new customer. */
    public static StartPaymentCommand newOrderPayment(String amount) {
        return new StartPaymentCommand(UUID.randomUUID(), newAccountId(), rupees(amount));
    }
}