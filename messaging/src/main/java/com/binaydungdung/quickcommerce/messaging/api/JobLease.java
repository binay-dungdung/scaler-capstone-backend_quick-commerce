package com.binaydungdung.quickcommerce.messaging.api;

import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * Lets one instance at a time run a job, through a row in messaging.job_leases. An instance holds the lease while its
 * time has not run out and renews it each time it works; another instance can take it only after it runs out. Taking
 * and renewing is one conditional UPDATE in its own short transaction, so no row stays locked while the job works.
 * The clocks of the instances must agree to well within the lease time, which NTP gives.
 */
public class JobLease {

    private final JdbcTemplate jdbc;
    private final Clock clock;

    public JobLease(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** Takes or renews the lease for leaseFor and returns true, or returns false while another holder has it. */
    public boolean tryHold(String name, String holder, Duration leaseFor) {
        Instant now = clock.instant();
        return jdbc.update("""
                INSERT INTO messaging.job_leases AS lease (name, holder, held_until) VALUES (?, ?, ?)
                ON CONFLICT (name) DO UPDATE SET holder = EXCLUDED.holder, held_until = EXCLUDED.held_until
                WHERE lease.holder = EXCLUDED.holder OR lease.held_until < ?""",
                name, holder, Timestamp.from(now.plus(leaseFor)), Timestamp.from(now)) == 1;
    }

    /** Gives the lease up at once, so another instance does not wait for it to run out. */
    public void release(String name, String holder) {
        jdbc.update("UPDATE messaging.job_leases SET held_until = '-infinity' WHERE name = ? AND holder = ?",
                name, holder);
    }
}
