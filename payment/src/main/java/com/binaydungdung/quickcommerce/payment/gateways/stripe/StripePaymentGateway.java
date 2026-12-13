package com.binaydungdung.quickcommerce.payment.gateways.stripe;

import com.binaydungdung.quickcommerce.payment.api.GatewayName;
import com.binaydungdung.quickcommerce.payment.api.PaymentId;
import com.binaydungdung.quickcommerce.payment.gateways.CapturedPayment;
import com.binaydungdung.quickcommerce.payment.gateways.GatewayOrder;
import com.binaydungdung.quickcommerce.payment.gateways.GatewayRefund;
import com.binaydungdung.quickcommerce.payment.gateways.GatewayUnavailableException;
import com.binaydungdung.quickcommerce.payment.gateways.MinorUnits;
import com.binaydungdung.quickcommerce.payment.gateways.PaymentGateway;
import com.binaydungdung.quickcommerce.payment.gateways.RefundReference;
import com.binaydungdung.quickcommerce.shared.domain.money.Money;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Stripe's PaymentIntents API over plain HTTPS with Spring's RestClient, signed in with the secret key as a bearer
 * token. A test mode key (sk_test_ or rk_test_) moves no real money. Requests are form encoded, as Stripe's API
 * expects, and every request names the API version, so that a change to the account's default version cannot change
 * the answers under us. Every call has a connect timeout and a read timeout.
 *
 * <p>A PaymentIntent is our gateway order. Unlike Razorpay, Stripe cannot find a PaymentIntent by a receipt: its search
 * lags behind by up to a minute and is not offered to accounts in India. So creating one sends our payment id as the
 * idempotency key instead: a retry of a call that timed out gets the PaymentIntent the first call created, not a second
 * one. Stripe keeps a key for at least 24 hours, and a payment runs out within an hour, so a retry always falls in that
 * window. Stripe also keeps an answer of 500 for the key, so a payment whose create failed that way stays without a
 * gateway order until it runs out.
 *
 * <p>The app pays a PaymentIntent with its client secret, which comes back when it is created, so createOrder returns
 * it with the id. Once our payment ends unpaid, closeOrder cancels the PaymentIntent, so that the customer can no
 * longer pay it.
 */
public class StripePaymentGateway implements PaymentGateway {

    static final String IDEMPOTENCY_KEY_HEADER = "Idempotency-Key";
    static final String VERSION_HEADER = "Stripe-Version";

    private static final Logger log = LoggerFactory.getLogger(StripePaymentGateway.class);
    /** The error code of a PaymentIntent that cannot be cancelled because it is already canceled or succeeded. */
    static final String UNEXPECTED_STATE = "payment_intent_unexpected_state";

    /** Stripe saying no to a refund: a bad request, a declined one, or a charge it does not know. */
    private static final Set<Integer> REFUSED = Set.of(400, 402, 404);

    private final RestClient client;

    public StripePaymentGateway(RestClient client) {
        this.client = client;
    }

    /** A client for baseUrl, such as https://api.stripe.com, that gives up after the timeouts. */
    public static StripePaymentGateway create(RestClient.Builder builder, String baseUrl, String secretKey,
                                              String apiVersion, Duration connectTimeout, Duration readTimeout) {
        JdkClientHttpRequestFactory requests = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(connectTimeout).build());
        requests.setReadTimeout(readTimeout);
        RestClient client = builder.clone()
                .baseUrl(baseUrl)
                .requestFactory(requests)
                .defaultHeaders(headers -> {
                    headers.setBearerAuth(secretKey);
                    headers.set(VERSION_HEADER, apiVersion);
                })
                .build();
        log.info("Stripe gateway is turned on in {} mode with API version {}",
                secretKey.contains("_test_") ? "test" : "live", apiVersion);
        return new StripePaymentGateway(client);
    }

    @Override
    public GatewayName name() {
        return GatewayName.STRIPE;
    }

    @Override
    public GatewayOrder createOrder(PaymentId paymentId, Money amount) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("amount", String.valueOf(MinorUnits.of(amount)));
        form.add("currency", amount.currency().getCurrencyCode().toLowerCase(Locale.ROOT));
        form.add("automatic_payment_methods[enabled]", "true");
        form.add("description", "Payment " + paymentId.value());
        form.add("metadata[" + StripePaymentIntent.PAYMENT_ID_KEY + "]", paymentId.value().toString());
        StripePaymentIntent intent = call("create a PaymentIntent", () -> client.post()
                .uri("/v1/payment_intents")
                .header(IDEMPOTENCY_KEY_HEADER, idempotencyKey(paymentId))
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .retrieve()
                .body(StripePaymentIntent.class));
        String id = requireId(intent);
        if (intent.clientSecret() == null || intent.clientSecret().isBlank()) {
            throw new GatewayUnavailableException("Stripe answered PaymentIntent " + id + " without its client secret");
        }
        return new GatewayOrder(id, intent.clientSecret());
    }

    /**
     * Always empty: Stripe has no lookup by our payment id that can be trusted right after a create. A retry is safe
     * anyway, because createOrder sends the payment id as the idempotency key.
     */
    @Override
    public Optional<GatewayOrder> findOrder(PaymentId paymentId) {
        return Optional.empty();
    }

    /**
     * Cancels the PaymentIntent as abandoned. Stripe answers 400 with payment_intent_unexpected_state for one that is
     * already canceled, which a second instance or an earlier run may have done, or that succeeded, whose money comes
     * back as a refund; neither is left to close.
     */
    @Override
    public void closeOrder(String gatewayOrderId) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("cancellation_reason", "abandoned");
        try {
            client.post()
                    .uri("/v1/payment_intents/{id}/cancel", gatewayOrderId)
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientResponseException e) {
            if (e.getStatusCode().value() == 400 && UNEXPECTED_STATE.equals(codeOf(e))) {
                log.info("PaymentIntent {} was not cancelled: it is already canceled or succeeded", gatewayOrderId);
                return;
            }
            throw unavailable("cancel a PaymentIntent", e);
        } catch (RestClientException e) {
            throw new GatewayUnavailableException("Stripe could not cancel a PaymentIntent: " + e.getMessage(), e);
        }
    }

    @Override
    public Optional<CapturedPayment> findCapturedPayment(String gatewayOrderId) {
        StripePaymentIntent intent = call("read a PaymentIntent", () -> client.get()
                .uri("/v1/payment_intents/{id}", gatewayOrderId)
                .retrieve()
                .body(StripePaymentIntent.class));
        requireId(intent);
        if (!intent.succeeded()) {
            return Optional.empty();
        }
        if (intent.latestCharge() == null || intent.latestCharge().isBlank()) {
            throw new GatewayUnavailableException("Stripe answered a succeeded PaymentIntent without its charge");
        }
        try {
            return Optional.of(new CapturedPayment(intent.latestCharge(), intent.received()));
        } catch (IllegalArgumentException e) {
            throw new GatewayUnavailableException("Stripe answered a PaymentIntent without a valid currency", e);
        }
    }

    /**
     * A refund of the whole charge, with the refund's idempotency key, so a second call for the same round gets the
     * refund the first call made. A refused refund is logged as an error and fails until a person sends it again.
     */
    @Override
    public GatewayRefund refund(String gatewayPaymentId, Money amount, RefundReference reference) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("charge", gatewayPaymentId);
        form.add("amount", String.valueOf(MinorUnits.of(amount)));
        reference.asNotes().forEach((key, value) -> form.add("metadata[" + key + "]", value));
        try {
            StripeRefund refund = client.post()
                    .uri("/v1/refunds")
                    .header(IDEMPOTENCY_KEY_HEADER, reference.idempotencyKey())
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form)
                    .retrieve()
                    .body(StripeRefund.class);
            return requireId(refund).toGatewayRefund();
        } catch (RestClientResponseException e) {
            if (REFUSED.contains(e.getStatusCode().value())) {
                String reason = reasonOf(e);
                log.error("Stripe refused refund {} of charge {}: {}", reference.refundId().value(), gatewayPaymentId,
                        reason);
                return GatewayRefund.refused(reason);
            }
            throw unavailable("refund a charge", e);
        } catch (RestClientException e) {
            throw new GatewayUnavailableException("Stripe could not refund a charge: " + e.getMessage(), e);
        }
    }

    @Override
    public GatewayRefund findRefund(String gatewayRefundId) {
        StripeRefund refund = call("read a refund", () -> client.get()
                .uri("/v1/refunds/{id}", gatewayRefundId)
                .retrieve()
                .body(StripeRefund.class));
        return requireId(refund).toGatewayRefund();
    }

    private static StripeRefund requireId(StripeRefund refund) {
        if (refund == null || refund.id() == null || refund.id().isBlank()) {
            throw new GatewayUnavailableException("Stripe answered without a refund id");
        }
        return refund;
    }

    private static String reasonOf(RestClientResponseException e) {
        try {
            StripeError error = e.getResponseBodyAs(StripeError.class);
            return error == null ? "Stripe gave no reason" : error.reason();
        } catch (RuntimeException unreadable) {
            return "Stripe answered HTTP " + e.getStatusCode().value();
        }
    }

    private static String codeOf(RestClientResponseException e) {
        try {
            StripeError error = e.getResponseBodyAs(StripeError.class);
            return error == null ? null : error.code();
        } catch (RuntimeException unreadable) {
            return null;
        }
    }

    /** Unique per payment, and the same for every retry of the same payment. */
    static String idempotencyKey(PaymentId paymentId) {
        return "payment-intent-" + paymentId.value();
    }

    private static String requireId(StripePaymentIntent intent) {
        if (intent == null || intent.id() == null || intent.id().isBlank()) {
            throw new GatewayUnavailableException("Stripe answered without a PaymentIntent id");
        }
        return intent.id();
    }

    /**
     * Any failure becomes GatewayUnavailableException. A 4xx answer other than 409 means our request or our key is
     * wrong, which trying again does not fix, so it is logged as an error for someone to look at. 409 means a call with
     * the same idempotency key is still running, and trying again later works.
     */
    private static <T> T call(String what, Supplier<T> request) {
        try {
            return request.get();
        } catch (RestClientResponseException e) {
            throw unavailable(what, e);
        } catch (RestClientException e) {
            throw new GatewayUnavailableException("Stripe could not " + what + ": " + e.getMessage(), e);
        }
    }

    private static GatewayUnavailableException unavailable(String what, RestClientResponseException e) {
        int status = e.getStatusCode().value();
        if (e.getStatusCode().is4xxClientError() && status != 409) {
            log.error("Stripe refused to {}: {} {}", what, status, e.getResponseBodyAsString());
        }
        return new GatewayUnavailableException("Stripe could not " + what + ": HTTP " + status, e);
    }
}
