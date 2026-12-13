package com.binaydungdung.quickcommerce.payment.controllers;

import com.binaydungdung.quickcommerce.payment.api.PaymentService;
import com.binaydungdung.quickcommerce.payment.dtos.PaymentQuery;
import com.binaydungdung.quickcommerce.payment.dtos.PaymentResponse;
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
import org.springframework.web.bind.annotation.RestController;

/** For platform admins answering a customer's question about a payment; the server's security rules check the role. */
@RestController
@Tag(name = "Payments admin")
public class AdminPaymentController {

    public static final String PATH = "/api/v1/admin/payments";

    private final PaymentService paymentService;

    public AdminPaymentController(PaymentService paymentService) {
        this.paymentService = paymentService;
    }

    @GetMapping(PATH)
    @Operation(summary = "Get the payment of an order")
    @ApiResponse(responseCode = "200", description = "The order's payment")
    @ApiResponse(responseCode = "400", description = "VALIDATION_FAILED: orderId missing or invalid",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    @ApiResponse(responseCode = "403", description = "The caller is not a platform admin", content = @Content)
    @ApiResponse(responseCode = "404", description = "PAYMENT_NOT_FOUND: the order has no online payment",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    public ResponseEntity<?> getPayment(@Valid PaymentQuery query) {
        return paymentService.findByOrderId(query.orderId())
                .<ResponseEntity<?>>map(payment -> ResponseEntity.ok().cacheControl(CacheControl.noStore())
                        .body(PaymentResponse.of(payment)))
                .orElseGet(() -> Problems.of(HttpStatus.NOT_FOUND, "PAYMENT_NOT_FOUND",
                        "This order has no online payment"));
    }
}