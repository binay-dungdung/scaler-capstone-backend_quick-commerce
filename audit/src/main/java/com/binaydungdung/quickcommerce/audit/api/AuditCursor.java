package com.binaydungdung.quickcommerce.audit.api;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Where a page of records ended: the last record's time and id. Records are listed newest first by (occurredAt, id),
 * so the next page starts right after it even when new records arrive in the meantime, which a page number would not
 * do. Sent to the client as an opaque string, so it can change without breaking clients.
 */
public record AuditCursor(Instant occurredAt, UUID id) {

    public AuditCursor {
        Objects.requireNonNull(occurredAt, "occurredAt must not be null");
        Objects.requireNonNull(id, "id must not be null");
    }

    public String encode() {
        String plain = occurredAt + "|" + id;
        return Base64.getUrlEncoder().withoutPadding().encodeToString(plain.getBytes(StandardCharsets.UTF_8));
    }

    /** Empty when the text is not a cursor this class made. */
    public static Optional<AuditCursor> decode(String text) {
        try {
            String plain = new String(Base64.getUrlDecoder().decode(text), StandardCharsets.UTF_8);
            int bar = plain.indexOf('|');
            if (bar < 0) {
                return Optional.empty();
            }
            return Optional.of(new AuditCursor(Instant.parse(plain.substring(0, bar)),
                    UUID.fromString(plain.substring(bar + 1))));
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }
}
