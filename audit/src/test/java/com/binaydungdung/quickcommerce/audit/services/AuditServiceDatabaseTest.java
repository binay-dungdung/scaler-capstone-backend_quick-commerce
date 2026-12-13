package com.binaydungdung.quickcommerce.audit.services;

import com.binaydungdung.quickcommerce.audit.TestAudit;
import com.binaydungdung.quickcommerce.audit.api.AuditRecordDetails;
import com.binaydungdung.quickcommerce.audit.api.AuditRecordPage;
import com.binaydungdung.quickcommerce.audit.api.AuditSearch;
import com.binaydungdung.quickcommerce.audit.api.AuditService;
import com.binaydungdung.quickcommerce.shared.audit.AuditActor;
import com.binaydungdung.quickcommerce.shared.audit.AuditRecorded;
import com.binaydungdung.quickcommerce.shared.audit.AuditTarget;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Records can never be deleted, so each test works with its own actor and targets instead of cleaning up.
 */
@SpringBootTest
class AuditServiceDatabaseTest {

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        TestAudit.register(registry);
    }

    @Autowired
    private AuditService auditService;
    @Autowired
    private AuditPartitions partitions;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private MeterRegistry meters;

    private final UUID binay = UUID.randomUUID();

    @Test
    void storeShouldKeepEveryFieldAndCreateMonthPartition() {
        AuditRecorded record = TestAudit.record(binay, "order.status-changed", TestAudit.NOW);

        assertThat(auditService.store(record)).isTrue();

        AuditRecordDetails stored = only(byActor(binay, 10));
        assertThat(stored.id()).isEqualTo(record.eventId());
        assertThat(stored.occurredAt()).isEqualTo(TestAudit.NOW);
        assertThat(stored.recordedAt()).isEqualTo(TestAudit.NOW);
        assertThat(stored.action()).isEqualTo("order.status-changed");
        assertThat(stored.actorType()).isEqualTo("ACCOUNT");
        assertThat(stored.actorId()).isEqualTo(binay);
        assertThat(stored.targetType()).isEqualTo("order");
        assertThat(stored.targetId()).isEqualTo(record.target().id());
        assertThat(stored.details()).isEqualTo(Map.of("to", "PICKING"));
        assertThat(stored.ipAddress()).isEqualTo("203.0.113.7");
        assertThat(stored.userAgent()).isEqualTo("QuickCommerce-Android/3.2");
        assertThat(partitions.partitionNames()).contains("records_y2026m12");
    }

    @Test
    void storeWhenSameRecordTwiceShouldKeepOne() {
        AuditRecorded record = TestAudit.record(binay, "order.status-changed", TestAudit.NOW);

        assertThat(auditService.store(record)).isTrue();
        assertThat(auditService.store(record)).isFalse();

        assertThat(byActor(binay, 10).records()).hasSize(1);
        assertThat(meters.counter("audit.records", "result", "repeated").count()).isPositive();
    }

    @Test
    void storeWhenSystemActorShouldKeepNoAccountId() {
        UUID eventId = UUID.randomUUID();
        AuditTarget refund = AuditTarget.of("refund", UUID.randomUUID());
        AuditRecorded record = new AuditRecorded(eventId, TestAudit.NOW, eventId, Optional.empty(),
                "refund.retry-requested", AuditActor.system(), refund, Map.of(), null, null);

        auditService.store(record);

        AuditRecordDetails stored = only(auditService.search(
                new AuditSearch(null, "refund", refund.id(), null, null, null, null, 10)));
        assertThat(stored.actorType()).isEqualTo("SYSTEM");
        assertThat(stored.actorId()).isNull();
        assertThat(stored.ipAddress()).isNull();
    }

    @Test
    void storeWhenOlderThanKeepTimeShouldSkipIt() {
        AuditRecorded record = TestAudit.record(binay, "order.status-changed",
                TestAudit.NOW.minus(Duration.ofDays(500)));

        assertThat(auditService.store(record)).isFalse();

        assertThat(byActor(binay, 10).records()).isEmpty();
        assertThat(partitions.partitionNames()).doesNotContain("records_y2025m08");
    }

    @Test
    void storeWhenMonthHasNoPartitionYetShouldCreateIt() {
        Instant later = Instant.parse("2027-08-15T12:00:00Z");

        auditService.store(TestAudit.record(binay, "order.status-changed", later));

        assertThat(partitions.partitionNames()).contains("records_y2027m08");
        assertThat(only(byActor(binay, 10)).occurredAt()).isEqualTo(later);
    }

    @Test
    void updateOrDeleteShouldBeRejectedByDatabase() {
        AuditRecorded record = TestAudit.record(binay, "order.status-changed", TestAudit.NOW);
        auditService.store(record);

        assertThatThrownBy(() -> jdbc.update("UPDATE audit.records SET action = 'order.placed' WHERE id = ?",
                record.eventId()))
                .isInstanceOf(DataAccessException.class)
                .rootCause().hasMessageContaining("cannot be changed or deleted");
        assertThatThrownBy(() -> jdbc.update("DELETE FROM audit.records WHERE id = ?", record.eventId()))
                .isInstanceOf(DataAccessException.class)
                .rootCause().hasMessageContaining("cannot be changed or deleted");
        assertThat(byActor(binay, 10).records()).hasSize(1);
    }

    @Test
    void searchShouldPageNewestFirstWithCursor() {
        List<UUID> stored = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            AuditRecorded record = TestAudit.record(binay, "order.status-changed",
                    TestAudit.NOW.minusSeconds(i * 60L));
            auditService.store(record);
            stored.add(record.eventId());
        }

        AuditRecordPage first = byActor(binay, 2);
        AuditRecordPage second = auditService.search(new AuditSearch(binay, null, null, null, null, null,
                first.next(), 2));
        AuditRecordPage last = auditService.search(new AuditSearch(binay, null, null, null, null, null,
                second.next(), 2));

        assertThat(first.records()).extracting(AuditRecordDetails::id).containsExactly(stored.get(0), stored.get(1));
        assertThat(second.records()).extracting(AuditRecordDetails::id).containsExactly(stored.get(2),
                stored.get(3));
        assertThat(last.records()).extracting(AuditRecordDetails::id).containsExactly(stored.get(4));
        assertThat(last.next()).isNull();
    }

    @Test
    void searchShouldMatchEveryFilterGiven() {
        AuditRecorded granted = TestAudit.record(binay, "account.role-granted", TestAudit.NOW.minusSeconds(120));
        AuditRecorded revoked = TestAudit.record(binay, "account.role-revoked", TestAudit.NOW.minusSeconds(60));
        AuditRecorded other = TestAudit.record(UUID.randomUUID(), "account.role-granted", TestAudit.NOW);
        auditService.store(granted);
        auditService.store(revoked);
        auditService.store(other);

        assertThat(search(binay, null, null, "account.role-granted", null, null))
                .containsExactly(granted.eventId());
        assertThat(search(null, "order", granted.target().id(), null, null, null))
                .containsExactly(granted.eventId());
        assertThat(search(binay, null, null, null, TestAudit.NOW.minusSeconds(60), null))
                .containsExactly(revoked.eventId());
        assertThat(search(binay, null, null, null, null, TestAudit.NOW.minusSeconds(60)))
                .containsExactly(granted.eventId());
        assertThat(search(binay, "refund", null, null, null, null)).isEmpty();
    }

    private List<UUID> search(UUID actorId, String targetType, String targetId, String action, Instant from,
                              Instant to) {
        return auditService.search(new AuditSearch(actorId, targetType, targetId, action, from, to, null, 50))
                .records().stream().map(AuditRecordDetails::id).toList();
    }

    private AuditRecordPage byActor(UUID actorId, int size) {
        return auditService.search(new AuditSearch(actorId, null, null, null, null, null, null, size));
    }

    private static AuditRecordDetails only(AuditRecordPage page) {
        assertThat(page.records()).hasSize(1);
        return page.records().get(0);
    }
}
