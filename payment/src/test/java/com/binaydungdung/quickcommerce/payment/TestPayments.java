package com.binaydungdung.quickcommerce.payment;

import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.payment.api.StartPaymentCommand;
import com.binaydungdung.quickcommerce.shared.domain.money.Money;
import com.binaydungdung.quickcommerce.shared.testing.TestPostgres;
import org.springframework.test.context.DynamicPropertyRegistry;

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

    /**
     * Points a test at the shared Postgres container with the payment schema. The tests share one app context, and
     * with it the gateways' circuit breakers, so a circuit opens only after 100 failures in a row: failures one test
     * causes never open it for the next. PaymentFailoverDatabaseTest sets its own lower number.
     */
    public static void registerDatabase(DynamicPropertyRegistry registry) {
        TestPostgres.register(registry, "payment");
        registry.add("payment.new-payments-gateway", () -> "SIMULATED");
        registry.add("payment.simulated.enabled", () -> "true");
        registry.add("payment.simulated.webhook-secret", () -> WEBHOOK_SECRET);
        registry.add("payment.circuit-breaker.failures-to-open", () -> "100");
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