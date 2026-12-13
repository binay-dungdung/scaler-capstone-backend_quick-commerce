package com.binaydungdung.quickcommerce.catalog.controllers;

import com.binaydungdung.quickcommerce.catalog.api.AddCategoryFailure;
import com.binaydungdung.quickcommerce.catalog.api.AddProductFailure;
import com.binaydungdung.quickcommerce.catalog.api.CatalogService;
import com.binaydungdung.quickcommerce.catalog.api.ProductDetails;
import com.binaydungdung.quickcommerce.catalog.dtos.AddCategoryRequest;
import com.binaydungdung.quickcommerce.catalog.dtos.AddProductRequest;
import com.binaydungdung.quickcommerce.catalog.dtos.CategoryResponse;
import com.binaydungdung.quickcommerce.catalog.dtos.ProductResponse;
import com.binaydungdung.quickcommerce.shared.web.ApiDocs;
import com.binaydungdung.quickcommerce.shared.web.Problems;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;

/** Only catalog admins and platform admins reach these endpoints; the server's security rules check the role. */
@RestController
@Tag(name = "Catalog admin")
public class AdminCatalogController {

    public static final String CATEGORIES_PATH = "/api/v1/admin/categories";
    public static final String PRODUCTS_PATH = "/api/v1/admin/products";

    private final CatalogService catalogService;

    public AdminCatalogController(CatalogService catalogService) {
        this.catalogService = catalogService;
    }

    @PostMapping(CATEGORIES_PATH)
    @Operation(summary = "Add a category",
        description = "Without parentId the category is top-level. With it, the category is a subcategory of that "
            + "top-level category. Names are unique under one parent, ignoring letter case.")
    @ApiResponse(responseCode = "201", description = "Added")
    @ApiResponse(responseCode = "400", description = """
        VALIDATION_FAILED, MALFORMED_REQUEST, UNKNOWN_PARENT_CATEGORY, or PARENT_IS_SUBCATEGORY when the parent is \
        itself a subcategory""",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    @ApiResponse(responseCode = "403", description = "The caller is not a catalog admin or platform admin",
        content = @Content)
    @ApiResponse(responseCode = "409", description = "CATEGORY_NAME_TAKEN",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    public ResponseEntity<?> addCategory(@Valid @RequestBody AddCategoryRequest request) {
        return catalogService.addCategory(request.toCommand()).fold(
                category -> ResponseEntity.status(HttpStatus.CREATED).body(CategoryResponse.of(category)),
                AdminCatalogController::problem);
    }

    @PostMapping(PRODUCTS_PATH)
    @Operation(summary = "Add a product",
        description = "The product is on sale at once, at the same price in every store.")
    @ApiResponse(responseCode = "201", description = "Added",
        headers = @Header(name = HttpHeaders.LOCATION, description = "The new product's public address",
            schema = @Schema(type = "string")))
    @ApiResponse(responseCode = "400", description = """
        VALIDATION_FAILED, MALFORMED_REQUEST, UNKNOWN_CATEGORY, or PRICE_ABOVE_MRP when the price is higher than the \
        MRP""",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    @ApiResponse(responseCode = "403", description = "The caller is not a catalog admin or platform admin",
        content = @Content)
    public ResponseEntity<?> addProduct(@Valid @RequestBody AddProductRequest request) {
        return catalogService.addProduct(request.toCommand()).fold(
                AdminCatalogController::created,
                AdminCatalogController::problem);
    }

    private static ResponseEntity<ProductResponse> created(ProductDetails product) {
        URI location = ServletUriComponentsBuilder.fromCurrentContextPath()
                .path(CatalogController.PRODUCT_PATH).buildAndExpand(product.id().value()).toUri();
        return ResponseEntity.created(location).body(ProductResponse.of(product));
    }

    private static ResponseEntity<?> problem(AddCategoryFailure failure) {
        if (failure instanceof AddCategoryFailure.NameTaken) {
            return Problems.of(HttpStatus.CONFLICT, "CATEGORY_NAME_TAKEN",
                    "A category with this name already exists here");
        }
        if (failure instanceof AddCategoryFailure.UnknownParent) {
            return Problems.of(HttpStatus.BAD_REQUEST, "UNKNOWN_PARENT_CATEGORY",
                    "There is no active category with the parent id");
        }
        if (failure instanceof AddCategoryFailure.ParentIsSubcategory) {
            return Problems.of(HttpStatus.BAD_REQUEST, "PARENT_IS_SUBCATEGORY",
                    "The parent is a subcategory; categories go only two levels deep");
        }
        throw new IllegalStateException("No response defined for " + failure.getClass().getName());
    }

    private static ResponseEntity<?> problem(AddProductFailure failure) {
        if (failure instanceof AddProductFailure.UnknownCategory) {
            return Problems.of(HttpStatus.BAD_REQUEST, "UNKNOWN_CATEGORY",
                    "There is no active category with this id");
        }
        if (failure instanceof AddProductFailure.PriceAboveMrp) {
            return Problems.of(HttpStatus.BAD_REQUEST, "PRICE_ABOVE_MRP", "The price must not be higher than the MRP");
        }
        throw new IllegalStateException("No response defined for " + failure.getClass().getName());
    }
}