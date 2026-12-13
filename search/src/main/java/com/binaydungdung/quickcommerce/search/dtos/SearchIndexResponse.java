package com.binaydungdung.quickcommerce.search.dtos;

import com.binaydungdung.quickcommerce.search.api.SearchIndexStatus;
import io.swagger.v3.oas.annotations.media.Schema;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

public record SearchIndexResponse(
        @Schema(requiredMode = REQUIRED, description = "The app is set to use the search index") boolean enabled,
        @Schema(requiredMode = REQUIRED, description = "This instance's searches use the index") boolean ready,
        @Schema(requiredMode = REQUIRED, example = "products-v1") String index,
        @Schema(requiredMode = REQUIRED, example = "products") String alias,
        @Schema(requiredMode = REQUIRED, description = "This instance is rebuilding the index") boolean rebuilding
) {

    public static SearchIndexResponse of(SearchIndexStatus status) {
        return new SearchIndexResponse(status.enabled(), status.ready(), status.index(), status.alias(),
                status.rebuilding());
    }
}
