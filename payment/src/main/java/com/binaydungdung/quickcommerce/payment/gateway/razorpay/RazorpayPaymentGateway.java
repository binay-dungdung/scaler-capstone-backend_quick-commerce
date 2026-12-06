package com.binaydungdung.quickcommerce.payment.gateway.razorpay;

import com.binaydungdung.quickcommerce.payment.api.GatewayName;
import com.binaydungdung.quickcommerce.payment.api.PaymentId;
import com.binaydungdung.quickcommerce.payment.gateway.CapturedPayment;
import com.binaydungdung.quickcommerce.payment.gateway.GatewayOrder;
import com.binaydungdung.quickcommerce.payment.gateway.GatewayUnavailableException;
import com.binaydungdung.quickcommerce.payment.gateway.MinorUnits;
import com.binaydungdung.quickcommerce.payment.gateway.PaymentGateway;
import com.binaydungdung.quickcommerce.shareddomain.money.Money;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Razorpay's Orders API over plain HTTPS with Spring's RestClient, signed in with the key id and key secret (HTTP
 * Basic). The key id starts with rzp_test_ in test mode, where no real money moves. Every call has a connect timeout
 * and a read timeout, so a slow Razorpay holds a request thread only for that long.
 *
 * <p>Razorpay must capture payments automatically (Dashboard, Account and Settings, Payment capture): a payment that is
 * only authorized is not counted as paid here, and Razorpay refunds it on its own after a while.
 */
public class RazorpayPaymentGateway implements PaymentGateway {

    private static final Logger log = LoggerFactory.getLogger(RazorpayPaymentGateway.class);
    private static final ParameterizedTypeReference<RazorpayList<RazorpayOrder>> ORDERS =
            new ParameterizedTypeReference<>() {
            };
    private static final ParameterizedTypeReference<RazorpayList<RazorpayPayment>> PAYMENTS =
            new ParameterizedTypeReference<>() {
            };

    private final RestClient client;

    public RazorpayPaymentGateway(RestClient client) {
        this.client = client;
    }

    /** A client for baseUrl, such as https://api.razorpay.com, that gives up after the timeouts. */
    public static RazorpayPaymentGateway create(RestClient.Builder builder, String baseUrl, String keyId,
                                                String keySecret, Duration connectTimeout, Duration readTimeout) {
        JdkClientHttpRequestFactory requests = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(connectTimeout).build());
        requests.setReadTimeout(readTimeout);
        RestClient client = builder.clone()
                .baseUrl(baseUrl)
                .requestFactory(requests)
                .defaultHeaders(headers -> headers.setBasicAuth(keyId, keySecret))
                .build();
        log.info("Razorpay gateway is turned on with key {}", keyId);
        return new RazorpayPaymentGateway(client);
    }

    @Override
    public GatewayName name() {
        return GatewayName.RAZORPAY;
    }

    @Override
    public GatewayOrder createOrder(PaymentId paymentId, Money amount) {
        Map<String, Object> body = Map.of(
                "amount", MinorUnits.of(amount),
                "currency", amount.currency().getCurrencyCode(),
                "receipt", receipt(paymentId),
                "notes", Map.of("payment_id", paymentId.value().toString()));
        RazorpayOrder order = call("create an order", () -> client.post()
                .uri("/v1/orders")
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(RazorpayOrder.class));
        return new GatewayOrder(requireId(order));
    }

    @Override
    public Optional<GatewayOrder> findOrder(PaymentId paymentId) {
        RazorpayList<RazorpayOrder> orders = call("find an order", () -> client.get()
                .uri(uri -> uri.path("/v1/orders").queryParam("receipt", receipt(paymentId)).build())
                .retrieve()
                .body(ORDERS));
        List<RazorpayOrder> found = orders == null ? List.of() : orders.items();
        if (found.size() > 1) {
            log.warn("Razorpay has {} orders for payment {}; the first one is used", found.size(), paymentId.value());
        }
        return found.stream().findFirst().map(order -> new GatewayOrder(requireId(order)));
    }

    @Override
    public Optional<CapturedPayment> findCapturedPayment(String gatewayOrderId) {
        RazorpayList<RazorpayPayment> payments = call("read an order's payments", () -> client.get()
                .uri("/v1/orders/{orderId}/payments", gatewayOrderId)
                .retrieve()
                .body(PAYMENTS));
        List<RazorpayPayment> captured = (payments == null ? List.<RazorpayPayment>of() : payments.items()).stream()
                .filter(RazorpayPayment::captured)
                .toList();
        if (captured.size() > 1) {
            log.error("Razorpay order {} has {} captured payments", gatewayOrderId, captured.size());
        }
        return captured.stream().findFirst()
                .map(payment -> new CapturedPayment(payment.id(),
                        MinorUnits.toMoney(payment.amount(), payment.currency())));
    }

    /** Our payment id, 36 characters, within Razorpay's limit of 40. */
    private static String receipt(PaymentId paymentId) {
        return paymentId.value().toString();
    }

    private static String requireId(RazorpayOrder order) {
        if (order == null || order.id() == null || order.id().isBlank()) {
            throw new GatewayUnavailableException("Razorpay answered without an order id");
        }
        return order.id();
    }

    /**
     * Any failure becomes GatewayUnavailableException. A 4xx answer means our request or our keys are wrong, which
     * trying again does not fix, so it is logged as an error for someone to look at.
     */
    private static <T> T call(String what, Supplier<T> request) {
        try {
            return request.get();
        } catch (RestClientResponseException e) {
            if (e.getStatusCode().is4xxClientError()) {
                log.error("Razorpay refused to {}: {} {}", what, e.getStatusCode().value(),
                        e.getResponseBodyAsString());
            }
            throw new GatewayUnavailableException(
                    "Razorpay could not " + what + ": HTTP " + e.getStatusCode().value(), e);
        } catch (RestClientException e) {
            throw new GatewayUnavailableException("Razorpay could not " + what + ": " + e.getMessage(), e);
        }
    }
}