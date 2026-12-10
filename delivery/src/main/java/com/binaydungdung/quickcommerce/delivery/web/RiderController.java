package com.binaydungdung.quickcommerce.delivery.web;

import com.binaydungdung.quickcommerce.delivery.api.RiderDetails;
import com.binaydungdung.quickcommerce.delivery.api.RiderService;
import com.binaydungdung.quickcommerce.identity.api.AccountId;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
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

    public RiderController(RiderService riderService) {
        this.riderService = riderService;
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
    @Operation(summary = "Start a shift", description = "The rider becomes AVAILABLE. Starting a shift that has "
        + "started changes nothing.")
    @ApiResponse(responseCode = "200", description = "The rider")
    @ApiResponse(responseCode = "403", description = "The caller does not have the RIDER role", content = @Content)
    @ApiResponse(responseCode = "404", description = "RIDER_NOT_FOUND: the caller has not been added to a store",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    public ResponseEntity<?> startShift(Principal principal) {
        return answer(riderService.startShift(caller(principal)));
    }

    @PostMapping("/shift/end")
    @Operation(summary = "End a shift", description = "The rider becomes OFF_DUTY. Ending a shift that has ended "
        + "changes nothing.")
    @ApiResponse(responseCode = "200", description = "The rider")
    @ApiResponse(responseCode = "403", description = "The caller does not have the RIDER role", content = @Content)
    @ApiResponse(responseCode = "404", description = "RIDER_NOT_FOUND: the caller has not been added to a store",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    public ResponseEntity<?> endShift(Principal principal) {
        return answer(riderService.endShift(caller(principal)));
    }

    private static AccountId caller(Principal principal) {
        return new AccountId(UUID.fromString(principal.getName()));
    }

    private static ResponseEntity<?> answer(Optional<RiderDetails> rider) {
        return rider.<ResponseEntity<?>>map(found -> ResponseEntity.ok().cacheControl(CacheControl.noStore())
                        .body(RiderResponse.of(found)))
                .orElseGet(() -> Problems.of(HttpStatus.NOT_FOUND, "RIDER_NOT_FOUND",
                        "You have not been added to a store as a rider"));
    }
}
