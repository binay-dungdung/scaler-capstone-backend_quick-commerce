package com.binaydungdung.quickcommerce.delivery.controllers;

import com.binaydungdung.quickcommerce.delivery.api.AddRiderFailure;
import com.binaydungdung.quickcommerce.delivery.api.RiderService;
import com.binaydungdung.quickcommerce.delivery.dtos.RiderResponse;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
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
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * For store operators and platform admins; the server's security rules check the role. A store operator manages the
 * riders of the stores they run only, and any other store gets 403 STORE_NOT_RUN_BY_CALLER before the service is
 * called.
 */
@RestController
@RequestMapping(AdminRiderController.PATH)
@Tag(name = "Rider admin")
public class AdminRiderController {

    public static final String PATH = "/api/v1/admin/stores/{storeId}/riders";

    /** Every path of this controller, for the server's security rules. */
    public static final String[] ALL_PATHS = {"/api/v1/admin/stores/*/riders", "/api/v1/admin/stores/*/riders/**"};

    private final RiderService riderService;
    private final StoreOperatorService storeOperators;

    public AdminRiderController(RiderService riderService, StoreOperatorService storeOperators) {
        this.riderService = riderService;
        this.storeOperators = storeOperators;
    }

    @GetMapping
    @Operation(summary = "List a store's riders", description = "The earliest added first, with whether each is on "
        + "a shift.")
    @ApiResponse(responseCode = "200", description = "The store's riders; empty for a store with none")
    @ApiResponse(responseCode = "403", description = "The caller is not a store operator or platform admin, or "
        + "STORE_NOT_RUN_BY_CALLER: a store operator who does not run this store",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    public ResponseEntity<?> listRiders(@PathVariable UUID storeId, HttpServletRequest http) {
        if (!runsStore(http, storeId)) {
            return storeNotRunByCaller();
        }
        List<RiderResponse> riders = riderService.listRiders(new StoreId(storeId)).stream()
                .map(RiderResponse::of)
                .toList();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(riders);
    }

    @PutMapping("/{accountId}")
    @Operation(summary = "Add a rider to a store",
        description = "The account needs the RIDER role first. The rider starts OFF_DUTY. Adding a rider who is "
            + "already at the store changes nothing and answers with the rider as they are.")
    @ApiResponse(responseCode = "200", description = "The rider")
    @ApiResponse(responseCode = "403", description = "The caller is not a store operator or platform admin, or "
        + "STORE_NOT_RUN_BY_CALLER: a store operator who does not run this store",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    @ApiResponse(responseCode = "404", description = "STORE_NOT_FOUND",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    @ApiResponse(responseCode = "409", description = "NOT_A_RIDER: no account with this id has the RIDER role, or "
        + "RIDER_AT_ANOTHER_STORE: the rider has to be removed from their store first",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    public ResponseEntity<?> addRider(@PathVariable UUID storeId, @PathVariable UUID accountId,
                                      HttpServletRequest http) {
        if (!runsStore(http, storeId)) {
            return storeNotRunByCaller();
        }
        AccountId addedBy = StoreStaff.of(http).accountId();
        return riderService.addRider(new StoreId(storeId), new AccountId(accountId), addedBy).fold(
                rider -> ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(RiderResponse.of(rider)),
                AdminRiderController::problem);
    }

    @DeleteMapping("/{accountId}")
    @Operation(summary = "Remove a rider from a store",
        description = "The account keeps the RIDER role and can be added to another store.")
    @ApiResponse(responseCode = "204", description = "Removed", content = @Content)
    @ApiResponse(responseCode = "403", description = "The caller is not a store operator or platform admin, or "
        + "STORE_NOT_RUN_BY_CALLER: a store operator who does not run this store",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    @ApiResponse(responseCode = "404", description = "RIDER_NOT_FOUND: the account is not a rider at this store",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    public ResponseEntity<?> removeRider(@PathVariable UUID storeId, @PathVariable UUID accountId,
                                         HttpServletRequest http) {
        if (!runsStore(http, storeId)) {
            return storeNotRunByCaller();
        }
        if (!riderService.removeRider(new StoreId(storeId), new AccountId(accountId))) {
            return Problems.of(HttpStatus.NOT_FOUND, "RIDER_NOT_FOUND", "This account is not a rider at this store");
        }
        return ResponseEntity.noContent().build();
    }

    private boolean runsStore(HttpServletRequest http, UUID storeId) {
        return storeOperators.runsStore(StoreStaff.of(http), new StoreId(storeId));
    }

    private static ResponseEntity<?> storeNotRunByCaller() {
        return Problems.of(HttpStatus.FORBIDDEN, "STORE_NOT_RUN_BY_CALLER", "You do not run this store");
    }

    private static ResponseEntity<?> problem(AddRiderFailure failure) {
        if (failure instanceof AddRiderFailure.StoreNotFound) {
            return Problems.of(HttpStatus.NOT_FOUND, "STORE_NOT_FOUND", "There is no store with this id");
        }
        if (failure instanceof AddRiderFailure.NotARider) {
            return Problems.of(HttpStatus.CONFLICT, "NOT_A_RIDER",
                    "There is no account with this id that has the RIDER role");
        }
        if (failure instanceof AddRiderFailure.AtAnotherStore) {
            return Problems.of(HttpStatus.CONFLICT, "RIDER_AT_ANOTHER_STORE",
                    "This rider works out of another store; remove them from it first");
        }
        throw new IllegalStateException("No response defined for " + failure.getClass().getName());
    }
}
