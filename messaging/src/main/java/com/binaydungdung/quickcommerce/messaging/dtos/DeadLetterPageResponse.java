package com.binaydungdung.quickcommerce.messaging.dtos;

import com.binaydungdung.quickcommerce.messaging.api.DeadLetterPage;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

public record DeadLetterPageResponse(
        @Schema(requiredMode = REQUIRED) List<DeadLetterResponse> deadLetters,
        @Schema(requiredMode = REQUIRED, example = "0") int page,
        @Schema(requiredMode = REQUIRED, example = "20") int size,
        @Schema(requiredMode = REQUIRED, description = "Whether the next page has any messages") boolean hasMore
) {

    public static DeadLetterPageResponse of(DeadLetterPage page) {
        return new DeadLetterPageResponse(page.deadLetters().stream().map(DeadLetterResponse::of).toList(),
                page.page(), page.size(), page.hasMore());
    }
}
