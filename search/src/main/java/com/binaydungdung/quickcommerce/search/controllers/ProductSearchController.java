package com.binaydungdung.quickcommerce.search.controllers;

import com.binaydungdung.quickcommerce.search.api.ProductSearchService;
import com.binaydungdung.quickcommerce.search.configs.ConditionalOnSearchEnabled;
import com.binaydungdung.quickcommerce.search.dtos.ProductSearchResponse;
import com.binaydungdung.quickcommerce.search.dtos.SearchQuery;
import com.binaydungdung.quickcommerce.search.dtos.SuggestQuery;
import com.binaydungdung.quickcommerce.search.dtos.SuggestionsResponse;
import com.binaydungdung.quickcommerce.shared.web.ApiDocs;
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
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;

/**
 * Open to everyone, like the catalog. Answers depend only on the query string, so browsers and CDNs may keep them for
 * 30 seconds; stock changes show up in the order within that time.
 */
@RestController
@ConditionalOnSearchEnabled
@Tag(name = "Search")
public class ProductSearchController {

    public static final String SEARCH_PATH = "/api/v1/products/search";
    public static final String SUGGEST_PATH = "/api/v1/products/suggest";

    private static final CacheControl CACHE_FOR_HALF_A_MINUTE =
            CacheControl.maxAge(Duration.ofSeconds(30)).cachePublic();

    private final ProductSearchService searchService;

    public ProductSearchController(ProductSearchService searchService) {
        this.searchService = searchService;
    }

    @GetMapping(SEARCH_PATH)
    @Operation(summary = "Search products",
        description = """
            Active products matching every word of q, best matches first. A typo in a longer word is forgiven \
            ("amul mlik"), words that mean the same find each other ("dahi" finds curd), and the start of a word is \
            enough ("amu mil"). With storeId, the products that store has in stock come first, and each product \
            says whether it is in stock there. If the search index is down, the database answers instead: then \
            only word starts match and stock does not change the order.""")
    @SecurityRequirements
    @ApiResponse(responseCode = "200", description = "One page of products; empty when nothing matches")
    @ApiResponse(responseCode = "400",
        description = "VALIDATION_FAILED: q missing or too long, storeId not a UUID, or page or size invalid",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    public ResponseEntity<ProductSearchResponse> searchProducts(@Valid SearchQuery query) {
        return ResponseEntity.ok().cacheControl(CACHE_FOR_HALF_A_MINUTE)
                .body(ProductSearchResponse.of(
                        searchService.searchProducts(query.q(), query.store(), query.toPaging())));
    }

    @GetMapping(SUGGEST_PATH)
    @Operation(summary = "Suggest products for a search box",
        description = """
            A few active products whose words start with every word typed so far, for showing while the customer \
            types. With storeId, that store's in-stock products come first.""")
    @SecurityRequirements
    @ApiResponse(responseCode = "200", description = "The suggestions; empty when nothing matches")
    @ApiResponse(responseCode = "400",
        description = "VALIDATION_FAILED: q missing or too long, storeId not a UUID, or size invalid",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    public ResponseEntity<SuggestionsResponse> suggestProducts(@Valid SuggestQuery query) {
        return ResponseEntity.ok().cacheControl(CACHE_FOR_HALF_A_MINUTE)
                .body(SuggestionsResponse.of(searchService.suggestProducts(query.q(), query.store(), query.limit())));
    }
}
