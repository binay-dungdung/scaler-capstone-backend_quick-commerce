package com.binaydungdung.quickcommerce.audit;

import com.binaydungdung.quickcommerce.messaging.testing.TestKafka;
import com.binaydungdung.quickcommerce.shared.audit.AuditActor;
import com.binaydungdung.quickcommerce.shared.audit.AuditRecorded;
import com.binaydungdung.quickcommerce.shared.audit.AuditTarget;
import com.binaydungdung.quickcommerce.shared.testing.TestPostgres;
import org.springframework.test.context.DynamicPropertyRegistry;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Shared setup and records for the audit tests. */
public final class TestAudit {

    public static final Instant NOW = AuditTestApplication.NOW;

    private TestAudit() {
    }

    public static void register(DynamicPropertyRegistry registry) {
        TestPostgres.register(registry, "audit");
        TestKafka.register(registry);
    }

    /** A record by the account about a new order of its own, so no two tests share a target. */
    public static AuditRecorded record(UUID actorId, String action, Instant occurredAt) {
        UUID eventId = UUID.randomUUID();
        return new AuditRecorded(eventId, occurredAt, eventId, Optional.empty(), action, AuditActor.account(actorId),
                AuditTarget.of("order", UUID.randomUUID()), Map.of("to", "PICKING"), "203.0.113.7",
                "QuickCommerce-Android/3.2");
    }
}
