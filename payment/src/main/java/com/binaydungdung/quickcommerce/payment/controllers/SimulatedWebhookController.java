package com.binaydungdung.quickcommerce.payment.controllers;

import com.binaydungdung.quickcommerce.payment.api.GatewayEvent;
import com.binaydungdung.quickcommerce.payment.api.GatewayEventOutcome;
import com.binaydungdung.quickcommerce.payment.api.GatewayName;
import com.binaydungdung.quickcommerce.payment.api.PaymentService;
import com.binaydungdung.quickcommerce.payment.configs.PaymentConfiguration;
import com.binaydungdung.quickcommerce.payment.dtos.SimulatedEventRequest;
import com.binaydungdung.quickcommerce.payment.dtos.WebhookResponse;
import com.binaydungdung.quickcommerce.payment.security.SimulatedWebhookSignature;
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
 * The simulated gateway's webhook, there only while that gateway is turned on. The gateway calls this; no access
 * token comes with it, so the server's security rules leave it open, and the signature is what proves the request is
 * from the gateway. The body is read as text, because the signature is over the exact bytes sent: JSON read into an
 * object and written again need not give the same text. Any 2xx answer stops the gateway from sending the event
 * again, so an event that changes nothing still gets 200, and only a request we cannot trust or read gets 4xx. The
 * counter payment.webhooks.rejected with tag gateway=simulated counts requests with a bad signature.
 */
@RestController
@ConditionalOnProperty(name = PaymentConfiguration.SIMULATED_ENABLED, havingValue = "true")
@Tag(name = "Payments")
public class SimulatedWebhookController {

    public static final String PATH = "/api/v1/payments/webhooks/simulated";
    public static final String TIMESTAMP_HEADER = "X-Webhook-Timestamp";
    public static final String SIGNATURE_HEADER = "X-Webhook-Signature";

    private static final Logger log = LoggerFactory.getLogger(SimulatedWebhookController.class);

    private final PaymentService paymentService;
    private final SimulatedWebhookSignature signature;
    private final ObjectMapper objectMapper;
    private final Counter rejected;

    public SimulatedWebhookController(PaymentService paymentService, SimulatedWebhookSignature signature,
                                      ObjectMapper objectMapper, MeterRegistry meters) {
        this.paymentService = paymentService;
        this.signature = signature;
        this.objectMapper = objectMapper;
        this.rejected = Counter.builder("payment.webhooks.rejected")
                .description("Webhook requests refused for a missing, wrong or old signature")
                .tag("gateway", "simulated")
                .register(meters);
    }

    @PostMapping(PATH)
    @SecurityRequirements
    @Operation(summary = "Receive a payment event from the simulated gateway",
            description = """
            For the simulated gateway only. The body is signed with the secret we share with the gateway: \
            X-Webhook-Signature is the hex HMAC-SHA256 of "timestamp.body", and X-Webhook-Timestamp is the Unix time \
            in seconds, at most 5 minutes from ours. Events of other types, events already received and events that \
            change nothing all answer 200.""")
    @ApiResponse(responseCode = "200", description = "outcome is APPLIED, DUPLICATE or IGNORED")
    @ApiResponse(responseCode = "400", description = "MALFORMED_REQUEST or VALIDATION_FAILED",
            content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    @ApiResponse(responseCode = "401", description = "INVALID_SIGNATURE: missing, wrong or too old",
            content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    public ResponseEntity<?> receive(@RequestHeader(name = TIMESTAMP_HEADER, required = false) String timestamp,
                                     @RequestHeader(name = SIGNATURE_HEADER, required = false) String sentSignature,
                                     @RequestBody String body) {
        if (!signature.isValid(timestamp, sentSignature, body)) {
            rejected.increment();
            log.warn("Simulated gateway webhook request with a missing, wrong or old signature was refused");
            return Problems.of(HttpStatus.UNAUTHORIZED, "INVALID_SIGNATURE", "The webhook signature is not valid");
        }
        SimulatedEventRequest request;
        try {
            request = objectMapper.readValue(body, SimulatedEventRequest.class);
        } catch (JsonProcessingException e) {
            return Problems.of(HttpStatus.BAD_REQUEST, "MALFORMED_REQUEST", "The body is not a gateway event");
        }
        Optional<GatewayEvent> event;
        try {
            event = request.toEvent();
        } catch (IllegalArgumentException e) {
            return Problems.of(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", e.getMessage());
        }
        GatewayEventOutcome outcome = event.map(e -> paymentService.recordGatewayEvent(GatewayName.SIMULATED, e))
                .orElse(GatewayEventOutcome.IGNORED);
        return ResponseEntity.ok(new WebhookResponse(outcome));
    }
}