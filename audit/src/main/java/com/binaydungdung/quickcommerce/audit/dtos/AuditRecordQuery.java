package com.binaydungdung.quickcommerce.audit.dtos;

import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

/**
 * Query parameters of a search. Every filter is optional; a value of the wrong form gets 400 VALIDATION_FAILED.
 */
public record AuditRecordQuery(
        @Parameter(description = "Only what this account did")
        UUID actorId,
        @Parameter(description = "Only what was done to things of this type", example = "account")
        @Pattern(regexp = "[a-z]+(-[a-z]+)*") @Size(max = 30) String targetType,
        @Parameter(description = "Only what was done to this thing; needs targetType")
        @Size(max = 100) String targetId,
        @Parameter(description = "Only this action", example = "account.role-granted")
        @Pattern(regexp = "[a-z]+(-[a-z]+)*\\.[a-z]+(-[a-z]+)*") @Size(max = 60) String action,
        @Parameter(description = "Only records at or after this time", example = "2026-12-01T00:00:00Z")
        Instant from,
        @Parameter(description = "Only records before this time", example = "2026-12-13T00:00:00Z")
        Instant to,
        @Parameter(description = "nextCursor of the previous page; leave out for the first page")
        @Size(max = 200) String cursor,
        @Parameter(description = "Records per page; 50 when left out", example = "50")
        @Min(1) @Max(MAX_SIZE) Integer size
) {

    static final int MAX_SIZE = 200;
    static final int DEFAULT_SIZE = 50;

    public int sizeOrDefault() {
        return size == null ? DEFAULT_SIZE : size;
    }
}
