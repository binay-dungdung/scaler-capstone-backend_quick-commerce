package com.binaydungdung.quickcommerce.payment.controllers;

import com.binaydungdung.quickcommerce.payment.api.GatewayEvent;
import com.binaydungdung.quickcommerce.payment.api.GatewayEventOutcome;
import com.binaydungdung.quickcommerce.payment.api.GatewayName;
import com.binaydungdung.quickcommerce.payment.api.PaymentService;
import com.binaydungdung.quickcommerce.payment.configs.PaymentConfiguration;
import com.binaydungdung.quickcommerce.payment.dtos.StripeWebhookRequest;
import com.binaydungdung.quickcommerce.payment.dtos.WebhookResponse;
import com.binaydungdung.quickcommerce.payment.security.StripeWebhookSignature;
import com.binaydungdung.quickcommerce.shared.web.ApiDocs;
import com.binaydungdung.quickcommerce.shared.web.Problems;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.util.Optional;

/**
 * Stripe's webhook, there only while Stripe is turned on. In Stripe's dashboard (Developers, Webhooks) the endpoint
 * is added with this path, the API version the app asks for, and the events payment_intent.succeeded,
 * payment_intent.payment_failed, refund.updated and refund.failed. No access token comes with it, so the server's
 * security rules leave it open, and the signature is what proves the request is from Stripe. The body is read as
 * text, because the signature is over the exact bytes sent. Stripe sends an event again until it gets a 2xx answer,
 * for up to three days, so an event that changes nothing still gets 200, and only a request we cannot trust or read
 * gets 4xx. The counter payment.webhooks.rejected with tag gateway=stripe counts requests with a bad or old
 * signature.
 */
@RestController
@ConditionalOnProperty(name = PaymentConfiguration.STRIPE_ENABLED, havingValue = "true")
@Tag(name = "Payments")
public class StripeWebhookController {

    public static final String PATH = "/api/v1/payments/webhooks/stripe";
    public static final String SIGNATURE_HEADER = "Stripe-Signature";

    private static final Logger log = LoggerFactory.getLogger(StripeWebhookController.class);

    private final PaymentService paymentService;
    private final StripeWebhookSignature signature;
    private final ObjectMapper objectMapper;
    private final Counter rejected;

    public StripeWebhookController(PaymentService paymentService, StripeWebhookSignature signature,
                                   ObjectMapper objectMapper, MeterRegistry meters) {
        this.paymentService = paymentService;
        this.signature = signature;
        this.objectMapper = objectMapper;
        this.rejected = Counter.builder("payment.webhooks.rejected")
                .description("Webhook requests refused for a missing, wrong or old signature")
                .tag("gateway", "stripe")
                .register(meters);
    }

    @PostMapping(PATH)
    @SecurityRequirements
    @Operation(summary = "Receive a payment event from Stripe",
        description = """
            For Stripe only. Stripe-Signature holds t, the Unix time in seconds, and v1, the hex HMAC-SHA256 of \
            "t.body" with the webhook's signing secret; t must be within 5 minutes of the server's clock. \
            payment_intent.succeeded, payment_intent.payment_failed, refund.updated and refund.failed are acted on; \
            other events, events already received and events that change nothing all answer 200.""")
    @ApiResponse(responseCode = "200", description = "outcome is APPLIED, DUPLICATE or IGNORED")
    @ApiResponse(responseCode = "400", description = "MALFORMED_REQUEST or VALIDATION_FAILED",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    @ApiResponse(responseCode = "401", description = "INVALID_SIGNATURE: missing, wrong or too old",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    public ResponseEntity<?> receive(@RequestHeader(name = SIGNATURE_HEADER, required = false) String sentSignature,
                                     @RequestBody String body) {
        if (!signature.isValid(sentSignature, body)) {
            rejected.increment();
            log.warn("Stripe webhook request with a missing, wrong or old signature was refused");
            return Problems.of(HttpStatus.UNAUTHORIZED, "INVALID_SIGNATURE", "The webhook signature is not valid");
        }
        StripeWebhookRequest request;
        try {
            request = objectMapper.readValue(body, StripeWebhookRequest.class);
        } catch (JsonProcessingException e) {
            return Problems.of(HttpStatus.BAD_REQUEST, "MALFORMED_REQUEST", "The body is not a Stripe event");
        }
        Optional<GatewayEvent> event;
        try {
            event = request.toEvent(objectMapper);
        } catch (IllegalArgumentException e) {
            return Problems.of(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", e.getMessage());
        }
        GatewayEventOutcome outcome = event.map(e -> paymentService.recordGatewayEvent(GatewayName.STRIPE, e))
                .orElse(GatewayEventOutcome.IGNORED);
        return ResponseEntity.ok(new WebhookResponse(outcome));
    }
}
