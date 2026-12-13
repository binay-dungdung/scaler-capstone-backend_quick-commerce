package com.binaydungdung.quickcommerce.delivery.controllers;

import com.binaydungdung.quickcommerce.delivery.api.DeliveryService;
import com.binaydungdung.quickcommerce.delivery.dtos.DeliveryResponse;
import com.binaydungdung.quickcommerce.shared.web.ApiDocs;
import com.binaydungdung.quickcommerce.shared.web.Problems;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreOperatorService;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreStaff;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * For store operators and platform admins; the server's security rules check the role. A store operator sees the
 * deliveries of the stores they run only, and any other store gets 403 STORE_NOT_RUN_BY_CALLER.
 */
@RestController
@Tag(name = "Rider admin")
public class AdminDeliveryController {

    public static final String PATH = "/api/v1/admin/deliveries";

    /** Every path of this controller, for the server's security rules. */
    public static final String[] ALL_PATHS = {PATH, PATH + "/**"};

    private final DeliveryService deliveryService;
    private final StoreOperatorService storeOperators;

    public AdminDeliveryController(DeliveryService deliveryService, StoreOperatorService storeOperators) {
        this.deliveryService = deliveryService;
        this.storeOperators = storeOperators;
    }

    @GetMapping(PATH)
    @Operation(summary = "List a store's deliveries that are not done",
        description = "Waiting for a rider, given to one, or picked up; the earliest packed first. Delivered orders "
            + "are in the store's order list.")
    @ApiResponse(responseCode = "200", description = "The deliveries")
    @ApiResponse(responseCode = "400", description = "storeId missing or not a UUID",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    @ApiResponse(responseCode = "403", description = "The caller is not a store operator or platform admin, or "
        + "STORE_NOT_RUN_BY_CALLER: a store operator who does not run this store",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    public ResponseEntity<?> listActiveDeliveries(@RequestParam UUID storeId, HttpServletRequest http) {
        StoreId store = new StoreId(storeId);
        if (!storeOperators.runsStore(StoreStaff.of(http), store)) {
            return Problems.of(HttpStatus.FORBIDDEN, "STORE_NOT_RUN_BY_CALLER", "You do not run this store");
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(deliveryService.listActiveDeliveries(store).stream().map(DeliveryResponse::of).toList());
    }
}
