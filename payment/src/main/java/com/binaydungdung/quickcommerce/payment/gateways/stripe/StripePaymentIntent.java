package com.binaydungdung.quickcommerce.payment.gateways.stripe;

import com.binaydungdung.quickcommerce.payment.gateways.MinorUnits;
import com.binaydungdung.quickcommerce.shared.domain.money.Money;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.Locale;
import java.util.Map;

/**
 * The fields we read of a Stripe PaymentIntent, which plays the part of a gateway order: the customer pays it on
 * Stripe's checkout screen, and may fail several times before one attempt succeeds. Amounts are in the currency's
 * smallest unit, such as paise, and the currency code is in lower case. latestCharge is the id of the last attempt's
 * charge; lastPaymentError says why the last attempt failed. metadata holds our payment id, which we send when we
 * create the PaymentIntent. clientSecret is what Stripe's checkout screen in the app confirms the payment with.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record StripePaymentIntent(
        String id,
        long amount,
        @JsonProperty("amount_received") long amountReceived,
        String currency,
        String status,
        @JsonProperty("client_secret") String clientSecret,
        @JsonProperty("latest_charge") String latestCharge,
        @JsonProperty("last_payment_error") PaymentError lastPaymentError,
        Map<String, String> metadata
) {

    static final String SUCCEEDED = "succeeded";
    static final String PAYMENT_ID_KEY = "payment_id";

    public StripePaymentIntent {
        metadata = metadata == null ? Map.of() : Map.copyOf(metadata);
    }

    public boolean succeeded() {
        return SUCCEEDED.equals(status);
    }

    /** The amount the customer paid. Throws IllegalArgumentException when the currency is missing or unknown. */
    public Money received() {
        if (currency == null || currency.isBlank()) {
            throw new IllegalArgumentException("currency must be set");
        }
        return MinorUnits.toMoney(amountReceived, currency.toUpperCase(Locale.ROOT));
    }

    /** True when we created it, which a PaymentIntent made by a payment link or in the dashboard is not. */
    public boolean isOurs() {
        return metadata.containsKey(PAYMENT_ID_KEY);
    }

    /** The failed attempt's charge, or the PaymentIntent itself when the attempt failed before a charge was made. */
    public String failedAttemptId() {
        if (lastPaymentError != null && lastPaymentError.charge() != null && !lastPaymentError.charge().isBlank()) {
            return lastPaymentError.charge();
        }
        return id;
    }

    /** Stripe's message for the customer, or its decline code or error code when there is no message. */
    public String failureReason() {
        if (lastPaymentError == null) {
            return null;
        }
        if (lastPaymentError.message() != null && !lastPaymentError.message().isBlank()) {
            return lastPaymentError.message();
        }
        if (lastPaymentError.declineCode() != null && !lastPaymentError.declineCode().isBlank()) {
            return lastPaymentError.declineCode();
        }
        return lastPaymentError.code();
    }

    /** The client secret is left out, so that it never reaches a log. */
    @Override
    public String toString() {
        return "StripePaymentIntent[id=" + id + ", status=" + status + "]";
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PaymentError(String charge, String code, @JsonProperty("decline_code") String declineCode,
                               String message) {
    }
}
