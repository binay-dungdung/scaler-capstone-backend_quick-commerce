package com.binaydungdung.quickcommerce.storenetwork.controllers;

import com.binaydungdung.quickcommerce.shared.web.ApiDocs;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreNetworkService;
import com.binaydungdung.quickcommerce.storenetwork.dtos.LocationQuery;
import com.binaydungdung.quickcommerce.storenetwork.dtos.ServingStoreResponse;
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

/**
 * Open to everyone, because the app asks for the delivery location before the customer logs in. The answer depends on
 * the time, so it is never cached.
 */
@RestController
@Tag(name = "Stores")
public class StoreController {

    public static final String SERVING_STORE_PATH = "/api/v1/stores/serving";

    private final StoreNetworkService storeNetworkService;

    public StoreController(StoreNetworkService storeNetworkService) {
        this.storeNetworkService = storeNetworkService;
    }

    @GetMapping(SERVING_STORE_PATH)
    @Operation(summary = "Find the store that delivers to a location now",
        description = """
            Answers 200 for every location. When serviceable is true, the nearest open store that covers the \
            location serves it. Otherwise reason is NOT_SERVICEABLE when no active store covers the location, or \
            STORE_CLOSED when stores cover it but none is open now; opensAt then says when the first one opens.""")
    @SecurityRequirements
    @ApiResponse(responseCode = "200", description = "Whether the location is served, and by which store")
    @ApiResponse(responseCode = "400", description = "VALIDATION_FAILED: latitude or longitude missing or invalid",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    public ResponseEntity<ServingStoreResponse> findServingStore(@Valid LocationQuery location) {
        ServingStoreResponse body = storeNetworkService.findServingStore(location.toGeoPoint())
                .fold(ServingStoreResponse::of, ServingStoreResponse::of);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
}