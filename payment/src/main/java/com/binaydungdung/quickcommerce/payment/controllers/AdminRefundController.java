package com.binaydungdung.quickcommerce.payment.controllers;

import com.binaydungdung.quickcommerce.payment.api.RefundDetails;
import com.binaydungdung.quickcommerce.payment.api.RefundId;
import com.binaydungdung.quickcommerce.payment.api.RefundService;
import com.binaydungdung.quickcommerce.payment.api.RetryRefundFailure;
import com.binaydungdung.quickcommerce.payment.dtos.RefundPageQuery;
import com.binaydungdung.quickcommerce.payment.dtos.RefundPageResponse;
import com.binaydungdung.quickcommerce.payment.dtos.RefundResponse;
import com.binaydungdung.quickcommerce.shared.web.ApiDocs;
import com.binaydungdung.quickcommerce.shared.web.Problems;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * For platform admins who look after refunds that failed; the server's security rules check the role. A refund fails
 * when the gateway refuses it, such as for a low balance, or cannot pay it out to the customer's bank.
 */
@RestController
@Tag(name = "Payments admin")
public class AdminRefundController {

    public static final String PATH = "/api/v1/admin/refunds";

    private final RefundService refundService;

    public AdminRefundController(RefundService refundService) {
        this.refundService = refundService;
    }

    @GetMapping(PATH)
    @Operation(summary = "List the failed refunds", description = "The refund that failed longest ago comes first.")
    @ApiResponse(responseCode = "200", description = "One page of FAILED refunds")
    @ApiResponse(responseCode = "400", description = "VALIDATION_FAILED: page or size out of range",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    @ApiResponse(responseCode = "403", description = "The caller is not a platform admin", content = @Content)
    public ResponseEntity<RefundPageResponse> listFailed(@Valid RefundPageQuery query) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(RefundPageResponse.of(refundService.listFailed(query.pageOrFirst(), query.sizeOrDefault())));
    }

    @GetMapping(PATH + "/{refundId}")
    @Operation(summary = "Get a refund")
    @ApiResponse(responseCode = "200", description = "The refund")
    @ApiResponse(responseCode = "403", description = "The caller is not a platform admin", content = @Content)
    @ApiResponse(responseCode = "404", description = "REFUND_NOT_FOUND",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    public ResponseEntity<?> getRefund(@PathVariable UUID refundId) {
        return refundService.findRefund(new RefundId(refundId))
                .<ResponseEntity<?>>map(AdminRefundController::ok)
                .orElseGet(AdminRefundController::notFound);
    }

    @PostMapping(PATH + "/{refundId}/retry")
    @Operation(summary = "Send a failed refund again",
        description = """
            Sends a FAILED refund to the gateway again, as a new refund in the next round; the refund job picks it up \
            within a minute. Fix why it failed first, such as adding money to the gateway balance.""")
    @ApiResponse(responseCode = "200", description = "The refund, PENDING in its next round")
    @ApiResponse(responseCode = "403", description = "The caller is not a platform admin", content = @Content)
    @ApiResponse(responseCode = "404", description = "REFUND_NOT_FOUND",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    @ApiResponse(responseCode = "409", description = "REFUND_NOT_FAILED: it is on its way or done",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    public ResponseEntity<?> retry(@PathVariable UUID refundId) {
        return refundService.retryRefund(new RefundId(refundId)).<ResponseEntity<?>>fold(
                AdminRefundController::ok,
                failure -> {
                    if (failure instanceof RetryRefundFailure.NotFailed notFailed) {
                        return Problems.of(HttpStatus.CONFLICT, "REFUND_NOT_FAILED",
                                "The refund is " + notFailed.status() + "; only a FAILED refund is sent again");
                    }
                    return notFound();
                });
    }

    private static ResponseEntity<?> ok(RefundDetails refund) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(RefundResponse.of(refund));
    }

    private static ResponseEntity<?> notFound() {
        return Problems.of(HttpStatus.NOT_FOUND, "REFUND_NOT_FOUND", "There is no such refund");
    }
}
