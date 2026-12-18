package com.binaydungdung.quickcommerce.audit.services;

import com.binaydungdung.quickcommerce.audit.TestAudit;
import com.binaydungdung.quickcommerce.shared.testing.MovableClock;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Instant;
import java.time.YearMonth;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = "audit.keep-for=P90D")
class AuditPartitionsTest {

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        TestAudit.register(registry);
    }

    @Autowired
    private AuditPartitions partitions;
    @Autowired
    private MovableClock clock;
    @Autowired
    private JdbcTemplate jdbc;

    @AfterEach
    void resetClock() {
        clock.moveTo(TestAudit.NOW);
    }

    @Test
    void createAheadShouldCreateThisMonthAndNextTwo() {
        partitions.createAhead();

        assertThat(partitions.partitionNames())
                .contains("records_y2026m12", "records_y2027m01", "records_y2027m02");
    }

    @Test
    void createAheadWhenRunTwiceShouldChangeNothing() {
        partitions.createAhead();
        int before = partitions.partitionNames().size();

        partitions.createAhead();

        assertThat(partitions.partitionNames()).hasSize(before);
    }

    @Test
    void dropExpiredShouldDropOnlyMonthsWhollyOlderThanKeepTime() {
        partitions.ensureFor(Instant.parse("2026-08-20T00:00:00Z"));
        partitions.ensureFor(Instant.parse("2026-09-20T00:00:00Z"));
        partitions.ensureFor(Instant.parse("2026-10-20T00:00:00Z"));

        int dropped = partitions.dropExpired();

        // 90 days before 2026-12-12 is 2026-09-13, so August has ended before it and September has not.
        assertThat(dropped).isEqualTo(1);
        assertThat(partitions.partitionNames()).doesNotContain("records_y2026m08")
                .contains("records_y2026m09", "records_y2026m10");
    }

    @Test
    void ensureForWhenPartitionWasDroppedShouldCreateItAgain() {
        partitions.ensureFor(Instant.parse("2026-11-20T00:00:00Z"));
        // 90 days before 2027-03-01 is 2026-12-01, when November ends; December is kept for the other tests.
        clock.moveTo(Instant.parse("2027-03-01T00:00:00Z"));
        partitions.dropExpired();
        assertThat(partitions.partitionNames()).doesNotContain("records_y2026m11");
        clock.moveTo(TestAudit.NOW);

        partitions.ensureFor(Instant.parse("2026-11-20T00:00:00Z"));

        assertThat(partitions.partitionNames()).contains("records_y2026m11");
    }

    @Test
    void isPastKeepTimeShouldBeTrueOnlyForMonthsThatWouldBeDropped() {
        assertThat(partitions.isPastKeepTime(Instant.parse("2026-08-31T23:59:59Z"))).isTrue();
        assertThat(partitions.isPastKeepTime(Instant.parse("2026-09-01T00:00:00Z"))).isFalse();
        assertThat(partitions.isPastKeepTime(TestAudit.NOW)).isFalse();
    }

    @Test
    void partitionShouldCoverWholeMonthInUtc() {
        partitions.ensureFor(Instant.parse("2027-03-10T00:00:00Z"));

        String bounds = boundsInUtc(AuditPartitions.name(YearMonth.of(2027, 3)));

        assertThat(bounds).isEqualTo(
                "FOR VALUES FROM ('2027-03-01 00:00:00+00') TO ('2027-04-01 00:00:00+00')");
    }

    // Postgres prints bounds in the connection's time zone, which follows the JVM's, so pin it to UTC here.
    private String boundsInUtc(String partitionName) {
        return jdbc.execute((ConnectionCallback<String>) connection -> {
            try (Statement statement = connection.createStatement()) {
                statement.execute("SET TIME ZONE 'UTC'");
                try (PreparedStatement query = connection.prepareStatement(
                        "SELECT pg_get_expr(relpartbound, oid) FROM pg_class WHERE relname = ?")) {
                    query.setString(1, partitionName);
                    try (ResultSet result = query.executeQuery()) {
                        result.next();
                        return result.getString(1);
                    }
                }
            } finally {
                try (Statement statement = connection.createStatement()) {
                    statement.execute("RESET TIME ZONE");
                }
            }
        });
    }
}