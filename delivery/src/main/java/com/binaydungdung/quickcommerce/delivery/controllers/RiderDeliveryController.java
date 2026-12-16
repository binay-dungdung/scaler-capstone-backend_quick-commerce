package com.binaydungdung.quickcommerce.delivery.controllers;

import com.binaydungdung.quickcommerce.delivery.api.DeliveryChangeFailure;
import com.binaydungdung.quickcommerce.delivery.api.DeliveryService;
import com.binaydungdung.quickcommerce.delivery.dtos.DeliveryResponse;
import com.binaydungdung.quickcommerce.delivery.dtos.RiderDeliveryResponse;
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
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;
import java.util.UUID;

/**
 * For riders; the server's security rules check the role, under the same paths as {@link RiderController}. A rider
 * sees and moves only the order they were given.
 */
@RestController
@Tag(name = "Riders")
public class RiderDeliveryController {

    public static final String CURRENT_PATH = "/api/v1/riders/me/delivery";
    public static final String PICK_UP_PATH = "/api/v1/riders/me/deliveries/{orderId}/pickup";
    public static final String DELIVER_PATH = "/api/v1/riders/me/deliveries/{orderId}/deliver";

    private final DeliveryService deliveryService;

    public RiderDeliveryController(DeliveryService deliveryService) {
        this.deliveryService = deliveryService;
    }

    @GetMapping(CURRENT_PATH)
    @Operation(summary = "Get the order the rider is carrying",
        description = "The store to pick it up from, where it goes, what is in it, and for cash on delivery the "
            + "amount to collect.")
    @ApiResponse(responseCode = "200", description = "The delivery and its order")
    @ApiResponse(responseCode = "403", description = "The caller does not have the RIDER role", content = @Content)
    @ApiResponse(responseCode = "404", description = "NO_CURRENT_DELIVERY: the rider has no order right now",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    public ResponseEntity<?> getCurrentDelivery(Principal principal) {
        return deliveryService.findCurrentDelivery(caller(principal))
                .<ResponseEntity<?>>map(current -> ResponseEntity.ok().cacheControl(CacheControl.noStore())
                        .body(RiderDeliveryResponse.of(current)))
                .orElseGet(() -> Problems.of(HttpStatus.NOT_FOUND, "NO_CURRENT_DELIVERY",
                        "You have no order to deliver right now"));
    }

    @PostMapping(PICK_UP_PATH)
    @Operation(summary = "Pick up the order at the store",
        description = "The order becomes OUT_FOR_DELIVERY. Picking it up twice changes nothing.")
    @ApiResponse(responseCode = "200", description = "The delivery")
    @ApiResponse(responseCode = "403", description = "The caller does not have the RIDER role", content = @Content)
    @ApiResponse(responseCode = "404", description = "DELIVERY_NOT_FOUND: the rider was not given this order",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    @ApiResponse(responseCode = "409", description = "DELIVERY_STATUS_NOT_ALLOWED: the order was delivered already",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    public ResponseEntity<?> pickUp(Principal principal, @PathVariable UUID orderId) {
        return deliveryService.pickUp(caller(principal), new OrderId(orderId)).fold(
                delivery -> ResponseEntity.ok(DeliveryResponse.of(delivery)),
                RiderDeliveryController::problem);
    }

    @PostMapping(DELIVER_PATH)
    @Operation(summary = "Hand the order to the customer",
        description = "The order becomes DELIVERED and the rider AVAILABLE, and the rider is given the next order "
            + "waiting at their store, if any. Delivering twice changes nothing.")
    @ApiResponse(responseCode = "200", description = "The delivery")
    @ApiResponse(responseCode = "403", description = "The caller does not have the RIDER role", content = @Content)
    @ApiResponse(responseCode = "404", description = "DELIVERY_NOT_FOUND: the rider was not given this order",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    @ApiResponse(responseCode = "409", description = "DELIVERY_STATUS_NOT_ALLOWED: the order was not picked up yet",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    public ResponseEntity<?> deliver(Principal principal, @PathVariable UUID orderId) {
        return deliveryService.deliver(caller(principal), new OrderId(orderId)).fold(
                delivery -> ResponseEntity.ok(DeliveryResponse.of(delivery)),
                RiderDeliveryController::problem);
    }

    private static AccountId caller(Principal principal) {
        return new AccountId(UUID.fromString(principal.getName()));
    }

    private static ResponseEntity<?> problem(DeliveryChangeFailure failure) {
        if (failure instanceof DeliveryChangeFailure.DeliveryNotFound) {
            return Problems.of(HttpStatus.NOT_FOUND, "DELIVERY_NOT_FOUND", "You were not given this order");
        }
        if (failure instanceof DeliveryChangeFailure.NotAllowed notAllowed) {
            return Problems.of(HttpStatus.CONFLICT, "DELIVERY_STATUS_NOT_ALLOWED",
                    "The delivery cannot move from " + notAllowed.from() + " to " + notAllowed.to());
        }
        throw new IllegalStateException("No response defined for " + failure.getClass().getName());
    }
}
