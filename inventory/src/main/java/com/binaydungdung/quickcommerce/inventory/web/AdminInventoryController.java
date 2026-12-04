package com.binaydungdung.quickcommerce.inventory.web;

import com.binaydungdung.quickcommerce.catalog.api.ProductId;
import com.binaydungdung.quickcommerce.inventory.api.InventoryService;
import com.binaydungdung.quickcommerce.inventory.api.ReceiveStockFailure;
import com.binaydungdung.quickcommerce.inventory.api.WriteOffFailure;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * For store operators and platform admins; the server's security rules check the role. The answers show exact counts,
 * which customers never see.
 */
@RestController
@Tag(name = "Inventory admin")
public class AdminInventoryController {

    public static final String RECEIPTS_PATH = "/api/v1/admin/inventory/receipts";
    public static final String WRITE_OFFS_PATH = "/api/v1/admin/inventory/write-offs";
    public static final String STOCK_PATH = "/api/v1/admin/inventory/stock";

    /** Every path of this controller, for the server's security rules. */
    public static final String ALL_PATHS = "/api/v1/admin/inventory/**";

    private final InventoryService inventoryService;

    public AdminInventoryController(InventoryService inventoryService) {
        this.inventoryService = inventoryService;
    }

    @PostMapping(RECEIPTS_PATH)
    @Operation(summary = "Record units that arrived at a store",
        description = "Adds the units to the store's stock of the product and answers with the new counts.")
    @ApiResponse(responseCode = "200", description = "The store's stock of the product after the receipt")
    @ApiResponse(responseCode = "400", description = "VALIDATION_FAILED, MALFORMED_REQUEST, UNKNOWN_STORE or "
        + "UNKNOWN_PRODUCT",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    @ApiResponse(responseCode = "403", description = "The caller is not a store operator or platform admin",
        content = @Content)
    public ResponseEntity<?> receiveStock(@Valid @RequestBody ReceiveStockRequest request) {
        return inventoryService.receiveStock(request.toCommand()).fold(
                level -> ResponseEntity.ok(StockLevelResponse.of(level)),
                AdminInventoryController::problem);
    }

    @PostMapping(WRITE_OFFS_PATH)
    @Operation(summary = "Write off units that cannot be sold",
        description = "Takes damaged, expired or lost units out of the store's stock. Units held for orders cannot "
            + "be written off.")
    @ApiResponse(responseCode = "200", description = "The store's stock of the product after the write-off")
    @ApiResponse(responseCode = "403", description = "The caller is not a store operator or platform admin",
        content = @Content)
    @ApiResponse(responseCode = "409", description = "NOT_ENOUGH_STOCK: fewer units are available",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    public ResponseEntity<?> writeOffStock(@Valid @RequestBody WriteOffStockRequest request) {
        return inventoryService.writeOffStock(request.toCommand()).fold(
                level -> ResponseEntity.ok(StockLevelResponse.of(level)),
                AdminInventoryController::problem);
    }

    @GetMapping(STOCK_PATH)
    @Operation(summary = "Get a store's stock of a product")
    @ApiResponse(responseCode = "200", description = "On hand, reserved and available units")
    @ApiResponse(responseCode = "400", description = "VALIDATION_FAILED: storeId or productId missing or invalid",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    @ApiResponse(responseCode = "403", description = "The caller is not a store operator or platform admin",
        content = @Content)
    @ApiResponse(responseCode = "404", description = "STOCK_NOT_FOUND: the store has never had the product",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    public ResponseEntity<?> getStock(@Valid StockQuery query) {
        return inventoryService.findStockLevel(new StoreId(query.storeId()), new ProductId(query.productId()))
                .<ResponseEntity<?>>map(level -> ResponseEntity.ok(StockLevelResponse.of(level)))
                .orElseGet(() -> Problems.of(HttpStatus.NOT_FOUND, "STOCK_NOT_FOUND",
                        "This store has never had this product"));
    }

    private static ResponseEntity<?> problem(ReceiveStockFailure failure) {
        if (failure instanceof ReceiveStockFailure.UnknownStore) {
            return Problems.of(HttpStatus.BAD_REQUEST, "UNKNOWN_STORE", "There is no store with this id");
        }
        if (failure instanceof ReceiveStockFailure.UnknownProduct) {
            return Problems.of(HttpStatus.BAD_REQUEST, "UNKNOWN_PRODUCT", "There is no active product with this id");
        }
        throw new IllegalStateException("No response defined for " + failure.getClass().getName());
    }

    private static ResponseEntity<?> problem(WriteOffFailure failure) {
        if (failure instanceof WriteOffFailure.NotEnoughStock notEnough) {
            return Problems.of(HttpStatus.CONFLICT, "NOT_ENOUGH_STOCK",
                    "Only " + notEnough.available() + " units are available to write off");
        }
        throw new IllegalStateException("No response defined for " + failure.getClass().getName());
    }
}