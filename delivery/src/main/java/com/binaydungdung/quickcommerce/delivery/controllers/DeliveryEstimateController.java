package com.binaydungdung.quickcommerce.delivery.controllers;

import com.binaydungdung.quickcommerce.delivery.api.DeliveryService;
import com.binaydungdung.quickcommerce.delivery.dtos.DeliveryEstimateResponse;
import com.binaydungdung.quickcommerce.delivery.dtos.EstimateQuery;
import com.binaydungdung.quickcommerce.shared.web.ApiDocs;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Public, like the serving store, so the app can show the time before the customer signs in. */
@RestController
@Tag(name = "Stores")
public class DeliveryEstimateController {

    public static final String PATH = "/api/v1/deliveries/estimate";

    private final DeliveryService deliveryService;

    public DeliveryEstimateController(DeliveryService deliveryService) {
        this.deliveryService = deliveryService;
    }

    @GetMapping(PATH)
    @Operation(summary = "Find how soon an order to a location would arrive",
        description = """
            Answers 200 for every location. When serviceable is true, estimatedDeliveryMinutes is how long an order \
            placed now would take, from the store's open orders, its riders on a shift and the distance; storeBusy \
            is true while the store takes no checkouts. Otherwise reason is NOT_SERVICEABLE or STORE_CLOSED, as for \
            the serving store.""")
    @SecurityRequirements
    @ApiResponse(responseCode = "200", description = "Whether the location is served, and how soon")
    @ApiResponse(responseCode = "400", description = "VALIDATION_FAILED: latitude or longitude missing or invalid",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    public ResponseEntity<DeliveryEstimateResponse> estimateDelivery(@Valid EstimateQuery destination) {
        DeliveryEstimateResponse body = deliveryService.estimateDelivery(destination.toGeoPoint())
                .fold(DeliveryEstimateResponse::of, DeliveryEstimateResponse::of);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
}
