package com.binaydungdung.quickcommerce.audit.api;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AuditCursorTest {

    private static final AuditCursor CURSOR = new AuditCursor(Instant.parse("2026-12-12T10:00:00.123456Z"),
            UUID.fromString("9d8c7b6a-5f4e-4d3c-8b2a-1f0e9d8c7b6a"));

    @Test
    void decodeShouldReturnWhatEncodeGave() {
        assertThat(AuditCursor.decode(CURSOR.encode())).contains(CURSOR);
    }

    @Test
    void encodeShouldBeSafeInUrl() {
        assertThat(CURSOR.encode()).matches("[A-Za-z0-9_-]+");
    }

    @Test
    void decodeWhenNotCursorShouldBeEmpty() {
        assertThat(AuditCursor.decode("not a cursor")).isEmpty();
        assertThat(AuditCursor.decode("")).isEmpty();
        assertThat(AuditCursor.decode(Base64.getUrlEncoder().encodeToString(
                "2026-12-12T10:00:00Z|not-a-uuid".getBytes(StandardCharsets.UTF_8)))).isEmpty();
        assertThat(AuditCursor.decode(Base64.getUrlEncoder().encodeToString(
                "no bar".getBytes(StandardCharsets.UTF_8)))).isEmpty();
    }
}
