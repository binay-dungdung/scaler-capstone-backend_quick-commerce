package com.binaydungdung.quickcommerce.payment.controllers;

import com.binaydungdung.quickcommerce.payment.api.GatewayEvent;
import com.binaydungdung.quickcommerce.payment.api.GatewayEventOutcome;
import com.binaydungdung.quickcommerce.payment.api.GatewayName;
import com.binaydungdung.quickcommerce.payment.api.PaymentService;
import com.binaydungdung.quickcommerce.payment.configs.PaymentConfiguration;
import com.binaydungdung.quickcommerce.payment.dtos.RazorpayWebhookRequest;
import com.binaydungdung.quickcommerce.payment.dtos.WebhookResponse;
import com.binaydungdung.quickcommerce.payment.security.RazorpayWebhookSignature;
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
 * Razorpay's webhook, there only while Razorpay is turned on. In Razorpay's dashboard the webhook is added with this
 * path, the webhook secret and the events payment.captured, payment.failed, refund.processed and refund.failed. No
 * access token comes with it, so the server's security rules leave it open, and the signature is what proves the
 * request is from Razorpay. The body is read as text, because the signature is over the exact bytes sent. Razorpay
 * sends an event again until it gets a 2xx answer within 5 seconds, and turns the webhook off after a day of
 * failures, so an event that changes nothing still gets 200, and only a request we cannot trust or read gets 4xx.
 * The counter payment.webhooks.rejected with tag gateway=razorpay counts requests with a bad signature.
 */
@RestController
@ConditionalOnProperty(name = PaymentConfiguration.RAZORPAY_ENABLED, havingValue = "true")
@Tag(name = "Payments")
public class RazorpayWebhookController {

    public static final String PATH = "/api/v1/payments/webhooks/razorpay";
    public static final String SIGNATURE_HEADER = "X-Razorpay-Signature";
    public static final String EVENT_ID_HEADER = "X-Razorpay-Event-Id";

    private static final Logger log = LoggerFactory.getLogger(RazorpayWebhookController.class);

    private final PaymentService paymentService;
    private final RazorpayWebhookSignature signature;
    private final ObjectMapper objectMapper;
    private final Counter rejected;

    public RazorpayWebhookController(PaymentService paymentService, RazorpayWebhookSignature signature,
                                     ObjectMapper objectMapper, MeterRegistry meters) {
        this.paymentService = paymentService;
        this.signature = signature;
        this.objectMapper = objectMapper;
        this.rejected = Counter.builder("payment.webhooks.rejected")
                .description("Webhook requests refused for a missing, wrong or old signature")
                .tag("gateway", "razorpay")
                .register(meters);
    }

    @PostMapping(PATH)
    @SecurityRequirements
    @Operation(summary = "Receive a payment event from Razorpay",
        description = """
            For Razorpay only. X-Razorpay-Signature is the hex HMAC-SHA256 of the body with the webhook secret, and \
            X-Razorpay-Event-Id is the event's id, the same each time Razorpay sends the event. payment.captured, \
            payment.failed, refund.processed and refund.failed are acted on; other events, events already received \
            and events that change nothing all answer 200.""")
    @ApiResponse(responseCode = "200", description = "outcome is APPLIED, DUPLICATE or IGNORED")
    @ApiResponse(responseCode = "400", description = "MALFORMED_REQUEST or VALIDATION_FAILED",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    @ApiResponse(responseCode = "401", description = "INVALID_SIGNATURE: missing or wrong",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    public ResponseEntity<?> receive(@RequestHeader(name = SIGNATURE_HEADER, required = false) String sentSignature,
                                     @RequestHeader(name = EVENT_ID_HEADER, required = false) String eventId,
                                     @RequestBody String body) {
        if (!signature.isValid(sentSignature, body)) {
            rejected.increment();
            log.warn("Razorpay webhook request with a missing or wrong signature was refused");
            return Problems.of(HttpStatus.UNAUTHORIZED, "INVALID_SIGNATURE", "The webhook signature is not valid");
        }
        if (eventId == null || eventId.isBlank()) {
            return Problems.of(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", EVENT_ID_HEADER + " must be set");
        }
        RazorpayWebhookRequest request;
        try {
            request = objectMapper.readValue(body, RazorpayWebhookRequest.class);
        } catch (JsonProcessingException e) {
            return Problems.of(HttpStatus.BAD_REQUEST, "MALFORMED_REQUEST", "The body is not a Razorpay event");
        }
        Optional<GatewayEvent> event;
        try {
            event = request.toEvent(eventId.strip());
        } catch (IllegalArgumentException e) {
            return Problems.of(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", e.getMessage());
        }
        GatewayEventOutcome outcome = event.map(e -> paymentService.recordGatewayEvent(GatewayName.RAZORPAY, e))
                .orElse(GatewayEventOutcome.IGNORED);
        return ResponseEntity.ok(new WebhookResponse(outcome));
    }
}