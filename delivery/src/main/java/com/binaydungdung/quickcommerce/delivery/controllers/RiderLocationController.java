package com.binaydungdung.quickcommerce.delivery.controllers;

import com.binaydungdung.quickcommerce.delivery.api.RiderLocationService;
import com.binaydungdung.quickcommerce.delivery.configs.ConditionalOnTrackingEnabled;
import com.binaydungdung.quickcommerce.delivery.dtos.RecordLocationRequest;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.shared.web.ApiDocs;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;
import java.util.UUID;

/**
 * For riders, under the rider paths the server's security rules keep for them. It is part of live tracking, so it
 * runs on the tracking server when that runs on its own.
 */
@RestController
@ConditionalOnTrackingEnabled
@Tag(name = "Riders")
public class RiderLocationController {

    public static final String PATH = RiderController.PATH + "/location";

    private final RiderLocationService locationService;

    public RiderLocationController(RiderLocationService locationService) {
        this.locationService = locationService;
    }

    @PostMapping(PATH)
    @Operation(summary = "Say where the rider is now",
        description = "The app sends this every few seconds while the rider is on a shift. The point goes onto the "
            + "rider location stream, and the customer whose order the rider carries sees the last one, usually "
            + "within a second.")
    @ApiResponse(responseCode = "204", description = "Taken", content = @Content)
    @ApiResponse(responseCode = "400", description = "VALIDATION_FAILED or MALFORMED_REQUEST",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    @ApiResponse(responseCode = "403", description = "The caller does not have the RIDER role", content = @Content)
    @ApiResponse(responseCode = "404", description = "RIDER_NOT_FOUND: the caller has not been added to a store",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    public ResponseEntity<?> recordLocation(Principal principal, @Valid @RequestBody RecordLocationRequest request) {
        AccountId rider = new AccountId(UUID.fromString(principal.getName()));
        if (!locationService.shareLocation(rider, request.toLocation())) {
            return RiderController.riderNotFound();
        }
        return ResponseEntity.noContent().build();
    }
}
