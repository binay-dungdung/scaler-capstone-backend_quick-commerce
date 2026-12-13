package com.binaydungdung.quickcommerce.catalog.controllers;

import com.binaydungdung.quickcommerce.catalog.api.CatalogService;
import com.binaydungdung.quickcommerce.catalog.api.CategoryId;
import com.binaydungdung.quickcommerce.catalog.api.ProductId;
import com.binaydungdung.quickcommerce.catalog.dtos.CategoriesResponse;
import com.binaydungdung.quickcommerce.catalog.dtos.PageQuery;
import com.binaydungdung.quickcommerce.catalog.dtos.ProductPageResponse;
import com.binaydungdung.quickcommerce.catalog.dtos.ProductResponse;
import com.binaydungdung.quickcommerce.catalog.dtos.SearchQuery;
import com.binaydungdung.quickcommerce.shared.web.ApiDocs;
import com.binaydungdung.quickcommerce.shared.web.Problems;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.UUID;

/**
 * Open to everyone, because customers browse before they log in. The answers are the same for every caller, so
 * browsers and CDNs may keep them for a minute; a new product or category shows up within that minute.
 */
@RestController
@Tag(name = "Catalog")
public class CatalogController {

    public static final String CATEGORIES_PATH = "/api/v1/categories";
    public static final String CATEGORY_PRODUCTS_PATH = "/api/v1/categories/{id}/products";
    public static final String SEARCH_PATH = "/api/v1/products/search";
    public static final String PRODUCT_PATH = "/api/v1/products/{id}";

    /** Every public catalog path, for the server's security rules. */
    public static final String[] PUBLIC_PATHS = {
            CATEGORIES_PATH,
            "/api/v1/categories/*/products",
            "/api/v1/products/*"
    };

    private static final CacheControl CACHE_FOR_A_MINUTE = CacheControl.maxAge(Duration.ofMinutes(1)).cachePublic();

    private final CatalogService catalogService;

    public CatalogController(CatalogService catalogService) {
        this.catalogService = catalogService;
    }

    @GetMapping(CATEGORIES_PATH)
    @Operation(summary = "List the categories",
        description = "Active top-level categories with their active subcategories, both sorted by name.")
    @SecurityRequirements
    @ApiResponse(responseCode = "200", description = "The categories")
    public ResponseEntity<CategoriesResponse> listCategories() {
        return ResponseEntity.ok().cacheControl(CACHE_FOR_A_MINUTE)
                .body(CategoriesResponse.of(catalogService.listCategories()));
    }

    @GetMapping(CATEGORY_PRODUCTS_PATH)
    @Operation(summary = "List the products in a category",
        description = """
            Active products sorted by name. For a top-level category this includes the products of its \
            subcategories.""")
    @SecurityRequirements
    @ApiResponse(responseCode = "200", description = "One page of products")
    @ApiResponse(responseCode = "400", description = "VALIDATION_FAILED: page or size invalid",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    @ApiResponse(responseCode = "404", description = "CATEGORY_NOT_FOUND",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    public ResponseEntity<?> listProducts(@PathVariable UUID id, @Valid PageQuery paging) {
        return catalogService.listProducts(new CategoryId(id), paging.toPaging())
                .<ResponseEntity<?>>map(page -> ResponseEntity.ok().cacheControl(CACHE_FOR_A_MINUTE)
                        .body(ProductPageResponse.of(page)))
                .orElseGet(() -> Problems.of(HttpStatus.NOT_FOUND, "CATEGORY_NOT_FOUND",
                        "There is no category with this id"));
    }

    @GetMapping(SEARCH_PATH)
    @Operation(summary = "Search products",
        description = """
            Active products whose name or brand has a word starting with each word of q, best matches first. \
            "amu mil" finds "Amul Taaza Toned Milk". Only letters and digits in q count.""")
    @SecurityRequirements
    @ApiResponse(responseCode = "200", description = "One page of products; empty when nothing matches")
    @ApiResponse(responseCode = "400",
        description = "VALIDATION_FAILED: q missing or too long, or page or size invalid",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    public ResponseEntity<ProductPageResponse> searchProducts(@Valid SearchQuery query) {
        return ResponseEntity.ok().cacheControl(CACHE_FOR_A_MINUTE)
                .body(ProductPageResponse.of(catalogService.searchProducts(query.q(), query.toPaging())));
    }

    @GetMapping(PRODUCT_PATH)
    @Operation(summary = "Get a product")
    @SecurityRequirements
    @ApiResponse(responseCode = "200", description = "The product")
    @ApiResponse(responseCode = "404", description = "PRODUCT_NOT_FOUND",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    public ResponseEntity<?> getProduct(@PathVariable UUID id) {
        return catalogService.findProduct(new ProductId(id))
                .<ResponseEntity<?>>map(product -> ResponseEntity.ok().cacheControl(CACHE_FOR_A_MINUTE)
                        .body(ProductResponse.of(product)))
                .orElseGet(() -> Problems.of(HttpStatus.NOT_FOUND, "PRODUCT_NOT_FOUND",
                        "There is no product with this id"));
    }
}