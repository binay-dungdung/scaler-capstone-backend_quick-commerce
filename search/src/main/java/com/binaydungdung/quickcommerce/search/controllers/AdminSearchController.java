package com.binaydungdung.quickcommerce.search.controllers;

import com.binaydungdung.quickcommerce.search.api.RebuildStart;
import com.binaydungdung.quickcommerce.search.api.SearchIndexService;
import com.binaydungdung.quickcommerce.search.configs.ConditionalOnSearchEnabled;
import com.binaydungdung.quickcommerce.search.dtos.SearchIndexResponse;
import com.binaydungdung.quickcommerce.shared.web.ApiDocs;
import com.binaydungdung.quickcommerce.shared.web.Problems;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/** For platform admins; the server's security rules check the role. Status and rebuild are of the calling instance. */
@RestController
@ConditionalOnSearchEnabled
@Tag(name = "Search admin")
public class AdminSearchController {

    public static final String INDEX_PATH = "/api/v1/admin/search/index";
    public static final String REBUILD_PATH = "/api/v1/admin/search/index/rebuild";

    private final SearchIndexService indexService;

    public AdminSearchController(SearchIndexService indexService) {
        this.indexService = indexService;
    }

    @GetMapping(INDEX_PATH)
    @Operation(summary = "Show the search index's state")
    @ApiResponse(responseCode = "200", description = "The state")
    @ApiResponse(responseCode = "403", description = "The caller is not a platform admin", content = @Content)
    public SearchIndexResponse getIndex() {
        return SearchIndexResponse.of(indexService.status());
    }

    @PostMapping(REBUILD_PATH)
    @Operation(summary = "Rebuild the search index",
        description = """
            Writes every product and every store's stock into the index again, in the background, then points \
            searches at it. Use it after the index lost data, or after search-index events went to the dead-letter \
            topic. Searches keep working meanwhile. If another instance is already rebuilding, this one leaves it \
            to that one.""")
    @ApiResponse(responseCode = "202", description = "Started")
    @ApiResponse(responseCode = "403", description = "The caller is not a platform admin", content = @Content)
    @ApiResponse(responseCode = "409", description = """
        REBUILD_RUNNING when this instance is rebuilding already, or SEARCH_INDEX_OFF when the index is turned off""",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    public ResponseEntity<?> rebuild() {
        RebuildStart start = indexService.startRebuild();
        return switch (start) {
            case STARTED -> ResponseEntity.accepted().body(SearchIndexResponse.of(indexService.status()));
            case ALREADY_RUNNING -> Problems.of(HttpStatus.CONFLICT, "REBUILD_RUNNING",
                    "This instance is rebuilding the search index already");
            case INDEX_OFF -> Problems.of(HttpStatus.CONFLICT, "SEARCH_INDEX_OFF",
                    "The search index is turned off; searches use the database");
        };
    }
}
