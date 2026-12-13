package com.binaydungdung.quickcommerce.audit.controllers;

import com.binaydungdung.quickcommerce.audit.api.AuditCursor;
import com.binaydungdung.quickcommerce.audit.api.AuditSearch;
import com.binaydungdung.quickcommerce.audit.api.AuditService;
import com.binaydungdung.quickcommerce.audit.dtos.AuditRecordPageResponse;
import com.binaydungdung.quickcommerce.audit.dtos.AuditRecordQuery;
import com.binaydungdung.quickcommerce.shared.web.ApiDocs;
import com.binaydungdung.quickcommerce.shared.web.Problems;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Optional;

/**
 * For platform admins, who look into who did what; the server's security rules check the role. Records appear here
 * shortly after the action, once the audit log has read them from Kafka. Searching the log is itself not recorded.
 */
@RestController
@Tag(name = "Audit admin")
public class AdminAuditController {

    public static final String PATH = "/api/v1/admin/audit-records";

    private final AuditService auditService;

    public AdminAuditController(AuditService auditService) {
        this.auditService = auditService;
    }

    @GetMapping(PATH)
    @Operation(summary = "Search the audit log",
        description = """
            Newest first. Every filter is optional and all of them must match. Page with nextCursor, which stays \
            right even while new records arrive.""")
    @ApiResponse(responseCode = "200", description = "One page of records")
    @ApiResponse(responseCode = "400", description = """
        VALIDATION_FAILED: a filter of the wrong form; TARGET_TYPE_REQUIRED: targetId without targetType; \
        INVALID_TIME_RANGE: from is not before to; INVALID_CURSOR: cursor is not one this API gave""",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    @ApiResponse(responseCode = "403", description = "The caller is not a platform admin", content = @Content)
    public ResponseEntity<?> search(@Valid AuditRecordQuery query) {
        if (query.targetId() != null && query.targetType() == null) {
            return Problems.of(HttpStatus.BAD_REQUEST, "TARGET_TYPE_REQUIRED",
                    "targetId needs targetType, since ids of different types can look alike");
        }
        if (query.from() != null && query.to() != null && !query.from().isBefore(query.to())) {
            return Problems.of(HttpStatus.BAD_REQUEST, "INVALID_TIME_RANGE", "from must be before to");
        }
        Optional<AuditCursor> cursor = query.cursor() == null ? Optional.empty() : AuditCursor.decode(query.cursor());
        if (query.cursor() != null && cursor.isEmpty()) {
            return Problems.of(HttpStatus.BAD_REQUEST, "INVALID_CURSOR",
                    "cursor must be a nextCursor this API gave");
        }
        AuditSearch search = new AuditSearch(query.actorId(), query.targetType(), query.targetId(), query.action(),
                query.from(), query.to(), cursor.orElse(null), query.sizeOrDefault());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(AuditRecordPageResponse.of(auditService.search(search)));
    }
}
