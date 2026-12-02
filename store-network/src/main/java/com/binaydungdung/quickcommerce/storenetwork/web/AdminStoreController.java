package com.binaydungdung.quickcommerce.storenetwork.web;

import com.binaydungdung.quickcommerce.storenetwork.api.DarkStoreDetails;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreNetworkService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.UUID;

/** Only platform admins reach these endpoints; the server's security rules check the role for every admin path. */
@RestController
@RequestMapping("/api/v1/admin/stores")
@Tag(name = "Store admin")
public class AdminStoreController {

    private final StoreNetworkService storeNetworkService;

    public AdminStoreController(StoreNetworkService storeNetworkService) {
        this.storeNetworkService = storeNetworkService;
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

    private static ResponseEntity<ProblemDetail> notFound() {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND,
                "There is no store with this id");
        problem.setProperty("code", "STORE_NOT_FOUND");
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(problem);
    }
}