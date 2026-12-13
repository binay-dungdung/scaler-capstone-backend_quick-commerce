package com.binaydungdung.quickcommerce.inventory.controllers;

import com.binaydungdung.quickcommerce.catalog.api.ProductId;
import com.binaydungdung.quickcommerce.inventory.api.InventoryService;
import com.binaydungdung.quickcommerce.inventory.dtos.AvailabilityQuery;
import com.binaydungdung.quickcommerce.inventory.dtos.AvailabilityResponse;
import com.binaydungdung.quickcommerce.shared.web.ApiDocs;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;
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
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Open to everyone, because customers browse before they log in. Stock changes with every order, so the answer must
 * not be kept by browsers or CDNs. The answer says only whether a product can be bought, never how many units the
 * store has.
 */
@RestController
@Tag(name = "Inventory")
public class AvailabilityController {

    public static final String AVAILABILITY_PATH = "/api/v1/stores/{storeId}/availability";

    /** The same path with any store id, for the server's security rules. */
    public static final String PUBLIC_PATH = "/api/v1/stores/*/availability";

    private final InventoryService inventoryService;

    public AvailabilityController(InventoryService inventoryService) {
        this.inventoryService = inventoryService;
    }

    @GetMapping(AVAILABILITY_PATH)
    @Operation(summary = "Check which products a store can sell now",
        description = """
            One answer per product, in the order asked: IN_STOCK, FEW_LEFT or OUT_OF_STOCK. A product the store has \
            never had, or an unknown store, is OUT_OF_STOCK. Holding units happens only at checkout, so IN_STOCK \
            here does not promise the units will still be there.""")
    @SecurityRequirements
    @ApiResponse(responseCode = "200", description = "The availability of each product")
    @ApiResponse(responseCode = "400", description = "VALIDATION_FAILED: productIds missing, invalid or more than 50",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    public ResponseEntity<AvailabilityResponse> checkAvailability(@PathVariable UUID storeId,
                                                                  @Valid AvailabilityQuery query) {
        StoreId store = new StoreId(storeId);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(AvailabilityResponse.of(store, inventoryService.checkAvailability(store,
                        query.productIds().stream().map(ProductId::new).toList())));
    }
}