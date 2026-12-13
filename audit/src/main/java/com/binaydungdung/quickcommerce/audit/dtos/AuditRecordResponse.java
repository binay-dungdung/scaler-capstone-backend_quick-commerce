package com.binaydungdung.quickcommerce.audit.dtos;

import com.binaydungdung.quickcommerce.audit.api.AuditRecordDetails;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

public record AuditRecordResponse(
        @Schema(requiredMode = REQUIRED) UUID id,
        @Schema(requiredMode = REQUIRED, description = "When it was done") Instant occurredAt,
        @Schema(requiredMode = REQUIRED, description = "When the audit log stored it, usually within a second")
        Instant recordedAt,
        @Schema(requiredMode = REQUIRED, example = "account.role-granted") String action,
        @Schema(requiredMode = REQUIRED) Actor actor,
        @Schema(requiredMode = REQUIRED) Target target,
        @Schema(requiredMode = REQUIRED, example = "{\"role\": \"STORE_OPERATOR\"}") Map<String, String> details,
        @Schema(example = "203.0.113.7", description = "Null when it was not done through a request")
        String ipAddress,
        @Schema(example = "QuickCommerce-Android/3.2") String userAgent
) {

    public static AuditRecordResponse of(AuditRecordDetails record) {
        return new AuditRecordResponse(record.id(), record.occurredAt(), record.recordedAt(), record.action(),
                new Actor(record.actorType(), record.actorId()), new Target(record.targetType(), record.targetId()),
                record.details(), record.ipAddress(), record.userAgent());
    }

    public record Actor(
            @Schema(requiredMode = REQUIRED, example = "ACCOUNT",
                    description = "ACCOUNT for a signed-in account, SYSTEM for the app itself, such as a job")
            String type,
            @Schema(description = "Null for SYSTEM") UUID accountId
    ) {
    }

    public record Target(
            @Schema(requiredMode = REQUIRED, example = "account") String type,
            @Schema(requiredMode = REQUIRED, example = "9d8c7b6a-5f4e-4d3c-8b2a-1f0e9d8c7b6a") String id
    ) {
    }
}
