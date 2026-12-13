package com.binaydungdung.quickcommerce.storenetwork.controllers;

import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.shared.web.ApiDocs;
import com.binaydungdung.quickcommerce.storenetwork.api.AssignOperatorFailure;
import com.binaydungdung.quickcommerce.storenetwork.api.DarkStoreDetails;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreNetworkService;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreOperatorService;
import com.binaydungdung.quickcommerce.storenetwork.dtos.AddDarkStoreRequest;
import com.binaydungdung.quickcommerce.storenetwork.dtos.DarkStoreResponse;
import com.binaydungdung.quickcommerce.storenetwork.dtos.StoreOperatorResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.security.Principal;
import java.util.List;
import java.util.UUID;

/** Only platform admins reach these endpoints; the server's security rules check the role for every admin path. */
@RestController
@RequestMapping("/api/v1/admin/stores")
@Tag(name = "Store admin")
public class AdminStoreController {

    private final StoreNetworkService storeNetworkService;
    private final StoreOperatorService storeOperators;

    public AdminStoreController(StoreNetworkService storeNetworkService, StoreOperatorService storeOperators) {
        this.storeNetworkService = storeNetworkService;
        this.storeOperators = storeOperators;
    }

    @PostMapping
    @Operation(summary = "Add a dark store",
        description = "The store is active at once and serves every location within its service radius while open.")
    @ApiResponse(responseCode = "201", description = "Added",
        headers = @Header(name = HttpHeaders.LOCATION, description = "The new store",
            schema = @Schema(type = "string")))
    @ApiResponse(responseCode = "400", description = "VALIDATION_FAILED or MALFORMED_REQUEST",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    @ApiResponse(responseCode = "403", description = "The caller is not a platform admin", content = @Content)
    public ResponseEntity<DarkStoreResponse> addDarkStore(@Valid @RequestBody AddDarkStoreRequest request) {
        DarkStoreDetails store = storeNetworkService.addDarkStore(request.toCommand());
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}").buildAndExpand(store.id().value()).toUri();
        return ResponseEntity.created(location).body(DarkStoreResponse.of(store));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get a dark store")
    @ApiResponse(responseCode = "200", description = "The store")
    @ApiResponse(responseCode = "403", description = "The caller is not a platform admin", content = @Content)
    @ApiResponse(responseCode = "404", description = "STORE_NOT_FOUND",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    public ResponseEntity<?> getDarkStore(@PathVariable UUID id) {
        return storeNetworkService.findDarkStore(new StoreId(id))
                .<ResponseEntity<?>>map(store -> ResponseEntity.ok(DarkStoreResponse.of(store)))
                .orElseGet(AdminStoreController::notFound);
    }

    @GetMapping("/{id}/operators")
    @Operation(summary = "List the store operators who run a store", description = "The earliest assigned first.")
    @ApiResponse(responseCode = "200", description = "The store's operators")
    @ApiResponse(responseCode = "403", description = "The caller is not a platform admin", content = @Content)
    @ApiResponse(responseCode = "404", description = "STORE_NOT_FOUND",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    public ResponseEntity<?> listOperators(@PathVariable UUID id) {
        StoreId storeId = new StoreId(id);
        if (storeNetworkService.findDarkStore(storeId).isEmpty()) {
            return notFound();
        }
        List<StoreOperatorResponse> operators = storeOperators.listOperators(storeId).stream()
                .map(StoreOperatorResponse::of)
                .toList();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(operators);
    }

    @PutMapping("/{id}/operators/{accountId}")
    @Operation(summary = "Let a store operator run a store",
        description = "The account needs the STORE_OPERATOR role first. Assigning an operator who already runs the "
            + "store changes nothing and answers with the first assignment.")
    @ApiResponse(responseCode = "200", description = "The assignment")
    @ApiResponse(responseCode = "403", description = "The caller is not a platform admin", content = @Content)
    @ApiResponse(responseCode = "404", description = "STORE_NOT_FOUND",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    @ApiResponse(responseCode = "409", description = "NOT_A_STORE_OPERATOR: no account with this id has the "
        + "STORE_OPERATOR role",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    public ResponseEntity<?> assignOperator(Principal principal, @PathVariable UUID id, @PathVariable UUID accountId) {
        AccountId assignedBy = new AccountId(UUID.fromString(principal.getName()));
        return storeOperators.assignOperator(new StoreId(id), new AccountId(accountId), assignedBy).fold(
                operator -> ResponseEntity.ok().cacheControl(CacheControl.noStore())
                        .body(StoreOperatorResponse.of(operator)),
                AdminStoreController::problem);
    }

    @DeleteMapping("/{id}/operators/{accountId}")
    @Operation(summary = "Stop a store operator from running a store",
        description = "Answers 204 whether or not the operator was running the store. The operator's next request "
            + "for the store is refused.")
    @ApiResponse(responseCode = "204", description = "The operator does not run the store", content = @Content)
    @ApiResponse(responseCode = "403", description = "The caller is not a platform admin", content = @Content)
    public ResponseEntity<Void> removeOperator(@PathVariable UUID id, @PathVariable UUID accountId) {
        storeOperators.removeOperator(new StoreId(id), new AccountId(accountId));
        return ResponseEntity.noContent().build();
    }

    private static ResponseEntity<?> problem(AssignOperatorFailure failure) {
        if (failure instanceof AssignOperatorFailure.StoreNotFound) {
            return notFound();
        }
        if (failure instanceof AssignOperatorFailure.NotAStoreOperator) {
            ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,
                    "There is no account with this id that has the STORE_OPERATOR role");
            problem.setProperty("code", "NOT_A_STORE_OPERATOR");
            return ResponseEntity.status(HttpStatus.CONFLICT).body(problem);
        }
        throw new IllegalStateException("No response defined for " + failure.getClass().getName());
    }

    private static ResponseEntity<ProblemDetail> notFound() {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND,
                "There is no store with this id");
        problem.setProperty("code", "STORE_NOT_FOUND");
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(problem);
    }
}