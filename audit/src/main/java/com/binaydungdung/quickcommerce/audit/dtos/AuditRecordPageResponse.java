package com.binaydungdung.quickcommerce.audit.dtos;

import com.binaydungdung.quickcommerce.audit.api.AuditRecordPage;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

public record AuditRecordPageResponse(
        @Schema(requiredMode = REQUIRED, description = "Newest first") List<AuditRecordResponse> records,
        @Schema(description = "Pass as cursor to get the next page; null on the last page") String nextCursor
) {

    public static AuditRecordPageResponse of(AuditRecordPage page) {
        return new AuditRecordPageResponse(page.records().stream().map(AuditRecordResponse::of).toList(),
                page.next() == null ? null : page.next().encode());
    }
}
