package com.binaydungdung.quickcommerce.delivery.controllers;

import com.binaydungdung.quickcommerce.delivery.api.EndShiftFailure;
import com.binaydungdung.quickcommerce.delivery.api.RiderDetails;
import com.binaydungdung.quickcommerce.delivery.api.RiderLocationService;
import com.binaydungdung.quickcommerce.delivery.api.RiderService;
import com.binaydungdung.quickcommerce.delivery.dtos.RecordLocationRequest;
import com.binaydungdung.quickcommerce.delivery.dtos.RiderResponse;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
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
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;
import java.util.Optional;
import java.util.UUID;

/** For riders; the server's security rules check the role. A rider sees and changes only their own shift. */
@RestController
@RequestMapping(RiderController.PATH)
@Tag(name = "Riders")
public class RiderController {

    public static final String PATH = "/api/v1/riders/me";

    /** Every path of this controller, for the server's security rules. */
    public static final String ALL_PATHS = "/api/v1/riders/**";

    private final RiderService riderService;
    private final RiderLocationService locationService;

    public RiderController(RiderService riderService, RiderLocationService locationService) {
        this.riderService = riderService;
        this.locationService = locationService;
    }

    @GetMapping
    @Operation(summary = "Get the caller's rider record", description = "The store they work out of and whether "
        + "they are on a shift.")
    @ApiResponse(responseCode = "200", description = "The rider")
    @ApiResponse(responseCode = "403", description = "The caller does not have the RIDER role", content = @Content)
    @ApiResponse(responseCode = "404", description = "RIDER_NOT_FOUND: the caller has not been added to a store",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    public ResponseEntity<?> getMe(Principal principal) {
        return answer(riderService.findRider(caller(principal)));
    }

    @PostMapping("/shift/start")
    @Operation(summary = "Start a shift", description = "The rider becomes AVAILABLE and is given the order that has "
        + "waited longest at their store, if any. Starting a shift that has started changes nothing.")
    @ApiResponse(responseCode = "200", description = "The rider")
    @ApiResponse(responseCode = "403", description = "The caller does not have the RIDER role", content = @Content)
    @ApiResponse(responseCode = "404", description = "RIDER_NOT_FOUND: the caller has not been added to a store",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    public ResponseEntity<?> startShift(Principal principal) {
        return answer(riderService.startShift(caller(principal)));
    }

    @PostMapping("/shift/end")
    @Operation(summary = "End a shift", description = "The rider becomes OFF_DUTY. Ending a shift that has ended "
        + "changes nothing. A rider carrying an order ends the shift after delivering it.")
    @ApiResponse(responseCode = "200", description = "The rider")
    @ApiResponse(responseCode = "403", description = "The caller does not have the RIDER role", content = @Content)
    @ApiResponse(responseCode = "404", description = "RIDER_NOT_FOUND: the caller has not been added to a store",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    @ApiResponse(responseCode = "409", description = "RIDER_ON_DELIVERY: the rider has an order to deliver first",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    public ResponseEntity<?> endShift(Principal principal) {
        return riderService.endShift(caller(principal)).fold(
                rider -> ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(RiderResponse.of(rider)),
                RiderController::problem);
    }

    @PostMapping("/location")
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
        if (!locationService.shareLocation(caller(principal), request.toLocation())) {
            return riderNotFound();
        }
        return ResponseEntity.noContent().build();
    }

    private static AccountId caller(Principal principal) {
        return new AccountId(UUID.fromString(principal.getName()));
    }

    private static ResponseEntity<?> answer(Optional<RiderDetails> rider) {
        return rider.<ResponseEntity<?>>map(found -> ResponseEntity.ok().cacheControl(CacheControl.noStore())
                        .body(RiderResponse.of(found)))
                .orElseGet(RiderController::riderNotFound);
    }

    private static ResponseEntity<?> problem(EndShiftFailure failure) {
        if (failure instanceof EndShiftFailure.NotARider) {
            return riderNotFound();
        }
        if (failure instanceof EndShiftFailure.OnDelivery) {
            return Problems.of(HttpStatus.CONFLICT, "RIDER_ON_DELIVERY", "Deliver your order before ending the shift");
        }
        throw new IllegalStateException("No response defined for " + failure.getClass().getName());
    }

    private static ResponseEntity<?> riderNotFound() {
        return Problems.of(HttpStatus.NOT_FOUND, "RIDER_NOT_FOUND", "You have not been added to a store as a rider");
    }
}
