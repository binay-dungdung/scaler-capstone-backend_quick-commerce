package com.binaydungdung.quickcommerce.audit.api;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * A stored audit record. actorId is null when the app itself did it. ipAddress and userAgent are null when it was not
 * done through an HTTP request, such as by a job.
 */
public record AuditRecordDetails(
        UUID id,
        Instant occurredAt,
        Instant recordedAt,
        String action,
        String actorType,
        UUID actorId,
        String targetType,
        String targetId,
        Map<String, String> details,
        String ipAddress,
        String userAgent
) {

    public AuditRecordDetails {
        details = Map.copyOf(details);
    }
}
