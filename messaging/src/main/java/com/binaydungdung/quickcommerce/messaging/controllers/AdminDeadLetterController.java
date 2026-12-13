package com.binaydungdung.quickcommerce.messaging.controllers;

import com.binaydungdung.quickcommerce.messaging.api.DeadLetterDetails;
import com.binaydungdung.quickcommerce.messaging.api.DeadLetterService;
import com.binaydungdung.quickcommerce.messaging.api.ReplayFailure;
import com.binaydungdung.quickcommerce.messaging.dtos.DeadLetterPageQuery;
import com.binaydungdung.quickcommerce.messaging.dtos.DeadLetterPageResponse;
import com.binaydungdung.quickcommerce.messaging.dtos.DeadLetterResponse;
import com.binaydungdung.quickcommerce.shared.web.ApiDocs;
import com.binaydungdung.quickcommerce.shared.web.Problems;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;
import java.util.UUID;

/**
 * For platform admins, who look at the messages a consumer gave up on and send them again once the cause is fixed;
 * the server's security rules check the role.
 */
@RestController
@Tag(name = "Messaging admin")
public class AdminDeadLetterController {

    public static final String PATH = "/api/v1/admin/dead-letters";

    private final DeadLetterService deadLetters;

    public AdminDeadLetterController(DeadLetterService deadLetters) {
        this.deadLetters = deadLetters;
    }

    @GetMapping(PATH)
    @Operation(summary = "List the messages consumers gave up on",
        description = "Only the ones not sent again yet, newest first.")
    @ApiResponse(responseCode = "200", description = "One page of messages")
    @ApiResponse(responseCode = "400", description = "VALIDATION_FAILED: page or size out of range",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    @ApiResponse(responseCode = "403", description = "The caller is not a platform admin", content = @Content)
    public ResponseEntity<DeadLetterPageResponse> listWaiting(@Valid DeadLetterPageQuery query) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(DeadLetterPageResponse.of(
                deadLetters.listWaiting(query.pageOrFirst(), query.sizeOrDefault())));
    }

    @GetMapping(PATH + "/{deadLetterId}")
    @Operation(summary = "Get a message a consumer gave up on")
    @ApiResponse(responseCode = "200", description = "The message")
    @ApiResponse(responseCode = "403", description = "The caller is not a platform admin", content = @Content)
    @ApiResponse(responseCode = "404", description = "DEAD_LETTER_NOT_FOUND",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    public ResponseEntity<?> getDeadLetter(@PathVariable UUID deadLetterId) {
        return deadLetters.find(deadLetterId)
                .<ResponseEntity<?>>map(AdminDeadLetterController::ok)
                .orElseGet(() -> notFound());
    }

    @PostMapping(PATH + "/{deadLetterId}/replay")
    @Operation(summary = "Send a message again",
        description = """
            Sends the message again to the topic it was first read from. Every consumer of that topic reads it again; \
            the ones that already handled the event skip it. Fix why it failed first.""")
    @ApiResponse(responseCode = "200", description = "The message, with replayedAt and replayedBy set")
    @ApiResponse(responseCode = "403", description = "The caller is not a platform admin", content = @Content)
    @ApiResponse(responseCode = "404", description = "DEAD_LETTER_NOT_FOUND",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    @ApiResponse(responseCode = "409", description = "DEAD_LETTER_ALREADY_REPLAYED",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    @ApiResponse(responseCode = "503", description = "KAFKA_UNAVAILABLE: Kafka did not take it; try again later",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    public ResponseEntity<?> replay(Principal principal, @PathVariable UUID deadLetterId) {
        return deadLetters.replay(deadLetterId, UUID.fromString(principal.getName())).<ResponseEntity<?>>fold(
                AdminDeadLetterController::ok,
                AdminDeadLetterController::problem);
    }

    private static ResponseEntity<?> ok(DeadLetterDetails deadLetter) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(DeadLetterResponse.of(deadLetter));
    }

    private static ResponseEntity<?> problem(ReplayFailure failure) {
        if (failure instanceof ReplayFailure.AlreadyReplayed replayed) {
            return Problems.of(HttpStatus.CONFLICT, "DEAD_LETTER_ALREADY_REPLAYED",
                    "The message was already sent again at " + replayed.replayedAt());
        }
        if (failure instanceof ReplayFailure.KafkaUnavailable) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).header(HttpHeaders.RETRY_AFTER, "5")
                    .body(Problems.of(HttpStatus.SERVICE_UNAVAILABLE, "KAFKA_UNAVAILABLE",
                            "Kafka did not take the message; try again shortly").getBody());
        }
        return notFound();
    }

    private static ResponseEntity<?> notFound() {
        return Problems.of(HttpStatus.NOT_FOUND, "DEAD_LETTER_NOT_FOUND", "There is no such message");
    }
}
