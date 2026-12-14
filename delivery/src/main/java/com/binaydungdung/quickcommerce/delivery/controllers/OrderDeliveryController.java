package com.binaydungdung.quickcommerce.delivery.controllers;

import com.binaydungdung.quickcommerce.delivery.api.DeliveryTrackingService;
import com.binaydungdung.quickcommerce.delivery.configs.ConditionalOnTrackingEnabled;
import com.binaydungdung.quickcommerce.delivery.dtos.DeliveryTrackingResponse;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.ordering.api.OrderId;
import com.binaydungdung.quickcommerce.shared.web.ApiDocs;
import com.binaydungdung.quickcommerce.shared.web.Problems;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;
import java.util.UUID;

/**
 * For customers, under the order paths the server's security rules keep for them. A customer sees only their own. It
 * is part of live tracking, so it runs on the tracking server when that runs on its own.
 */
@RestController
@ConditionalOnTrackingEnabled
@Tag(name = "Orders")
public class OrderDeliveryController {

    public static final String PATH = "/api/v1/orders/{orderId}/delivery";

    private final DeliveryTrackingService trackingService;

    public OrderDeliveryController(DeliveryTrackingService trackingService) {
        this.trackingService = trackingService;
    }

    @GetMapping(PATH)
    @Operation(summary = "Follow an order's delivery",
        description = "Whether a rider has it yet and, while the rider is on the way, where they last said they were. "
            + "The app asks again every few seconds.")
    @ApiResponse(responseCode = "200", description = "The delivery")
    @ApiResponse(responseCode = "403", description = "The caller is not a customer", content = @Content)
    @ApiResponse(responseCode = "404", description = "DELIVERY_NOT_FOUND: no such order of the caller's, or it is not "
        + "packed yet",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    public ResponseEntity<?> trackDelivery(Principal principal, @PathVariable UUID orderId) {
        AccountId customer = new AccountId(UUID.fromString(principal.getName()));
        return trackingService.trackDelivery(customer, new OrderId(orderId))
                .<ResponseEntity<?>>map(tracking -> ResponseEntity.ok().cacheControl(CacheControl.noStore())
                        .body(DeliveryTrackingResponse.of(tracking)))
                .orElseGet(() -> Problems.of(HttpStatus.NOT_FOUND, "DELIVERY_NOT_FOUND",
                        "This order has no delivery yet"));
    }
}
