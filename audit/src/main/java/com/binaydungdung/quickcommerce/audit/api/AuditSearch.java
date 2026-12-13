package com.binaydungdung.quickcommerce.audit.api;

import java.time.Instant;
import java.util.UUID;

/**
 * Which records to list; every filter is optional and they all have to match. targetId needs targetType, because ids
 * of different types can look alike. from is inclusive and to exclusive. after is where the last page ended, or null
 * for the first page.
 */
public record AuditSearch(
        UUID actorId,
        String targetType,
        String targetId,
        String action,
        Instant from,
        Instant to,
        AuditCursor after,
        int size
) {

    public AuditSearch {
        if (targetId != null && targetType == null) {
            throw new IllegalArgumentException("targetId needs targetType");
        }
        if (size < 1) {
            throw new IllegalArgumentException("size must be at least 1");
        }
    }
}
