package com.binaydungdung.quickcommerce.messaging.api;

import com.binaydungdung.quickcommerce.messaging.MessagingTestSupport;
import com.binaydungdung.quickcommerce.shared.testing.MovableClock;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Each test uses a lease name of its own, so the rows it creates never meet another test's. */
@SpringBootTest
class JobLeaseTest {

    private static final Duration LEASE_FOR = Duration.ofSeconds(30);

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        MessagingTestSupport.register(registry);
    }

    @Autowired
    private JdbcTemplate jdbc;

    private final MovableClock clock = new MovableClock(Instant.parse("2026-12-12T10:00:00Z"));
    private final String name = "test-job-" + UUID.randomUUID();

    @Test
    void tryHoldWhenJobIsNewShouldCreateLeaseAndHoldIt() {
        JobLease lease = new JobLease(jdbc, clock);

        assertThat(lease.tryHold(name, "instance-a", LEASE_FOR)).isTrue();

        assertThat(jdbc.queryForObject("SELECT holder FROM messaging.job_leases WHERE name = ?", String.class, name))
                .isEqualTo("instance-a");
    }

    @Test
    void tryHoldWhenAnotherHolderHasLeaseShouldRefuseUntilItRunsOut() {
        JobLease lease = new JobLease(jdbc, clock);
        lease.tryHold(name, "instance-a", LEASE_FOR);

        assertThat(lease.tryHold(name, "instance-b", LEASE_FOR)).isFalse();
        assertThat(lease.tryHold(name, "instance-a", LEASE_FOR)).isTrue();

        clock.moveBy(LEASE_FOR.plusSeconds(1));
        assertThat(lease.tryHold(name, "instance-b", LEASE_FOR)).isTrue();
        assertThat(lease.tryHold(name, "instance-a", LEASE_FOR)).isFalse();
    }

    @Test
    void releaseShouldLetAnotherHolderTakeLeaseAtOnce() {
        JobLease lease = new JobLease(jdbc, clock);
        lease.tryHold(name, "instance-a", LEASE_FOR);

        lease.release(name, "instance-b");
        assertThat(lease.tryHold(name, "instance-b", LEASE_FOR)).isFalse();

        lease.release(name, "instance-a");
        assertThat(lease.tryHold(name, "instance-b", LEASE_FOR)).isTrue();
    }
}
