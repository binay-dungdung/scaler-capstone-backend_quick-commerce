package com.binaydungdung.quickcommerce.payment.dtos;

import com.binaydungdung.quickcommerce.payment.api.RefundPage;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

public record RefundPageResponse(
        @Schema(requiredMode = REQUIRED) List<RefundResponse> refunds,
        @Schema(requiredMode = REQUIRED, example = "0") int page,
        @Schema(requiredMode = REQUIRED, example = "20") int size,
        @Schema(requiredMode = REQUIRED, description = "Whether the next page has any refunds") boolean hasMore
) {

    public static RefundPageResponse of(RefundPage page) {
        return new RefundPageResponse(page.refunds().stream().map(RefundResponse::of).toList(), page.page(),
                page.size(), page.hasMore());
    }
}
