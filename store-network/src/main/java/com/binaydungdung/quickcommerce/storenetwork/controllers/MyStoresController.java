package com.binaydungdung.quickcommerce.storenetwork.controllers;

import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreOperatorService;
import com.binaydungdung.quickcommerce.storenetwork.dtos.DarkStoreResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;
import java.util.List;
import java.util.UUID;

/** For store operators and platform admins; the server's security rules check the role. */
@RestController
@Tag(name = "Store admin")
public class MyStoresController {

    public static final String PATH = "/api/v1/admin/my-stores";

    private final StoreOperatorService storeOperators;

    public MyStoresController(StoreOperatorService storeOperators) {
        this.storeOperators = storeOperators;
    }

    @GetMapping(PATH)
    @Operation(summary = "List the stores the caller runs",
        description = "The store app shows these to pick from. A platform admin runs every store, but gets only the "
            + "stores they were assigned to here.")
    @ApiResponse(responseCode = "200", description = "The stores, the earliest assigned first")
    @ApiResponse(responseCode = "403", description = "The caller is not a store operator or platform admin",
        content = @Content)
    public ResponseEntity<List<DarkStoreResponse>> listMyStores(Principal principal) {
        AccountId caller = new AccountId(UUID.fromString(principal.getName()));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(storeOperators.listStoresRunBy(caller).stream().map(DarkStoreResponse::of).toList());
    }
}
