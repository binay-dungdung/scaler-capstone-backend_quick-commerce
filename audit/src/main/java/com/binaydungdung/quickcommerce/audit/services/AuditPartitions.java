package com.binaydungdung.quickcommerce.audit.services;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Creates and drops the monthly partitions of audit.records, named records_yYYYYmMM and covering one calendar month in
 * UTC. Every instance runs it; the partition DDL takes a transaction-level advisory lock, so two instances never
 * create or drop the same partition at once, and waits at most lockTimeout for the table, so a busy table makes the
 * job try again later instead of holding up the inserts queued behind it. Each instance remembers the months it knows
 * exist, so storing a record checks for its partition once a month, not once a record.
 */
public class AuditPartitions {

    private static final Logger log = LoggerFactory.getLogger(AuditPartitions.class);
    private static final String LOCK = "SELECT pg_advisory_xact_lock(hashtextextended('audit.partitions', 0))";
    private static final Pattern NAME = Pattern.compile("records_y(\\d{4})m(\\d{2})");
    private static final DateTimeFormatter BOUND = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssX");
    static final Duration LOCK_TIMEOUT = Duration.ofSeconds(5);

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;
    private final Duration keepFor;
    private final int monthsAhead;
    private final Clock clock;
    private final Set<YearMonth> known = ConcurrentHashMap.newKeySet();

    public AuditPartitions(JdbcTemplate jdbc, TransactionTemplate transaction, Duration keepFor, int monthsAhead,
                           Clock clock) {
        this.jdbc = jdbc;
        this.transaction = transaction;
        this.keepFor = keepFor;
        this.monthsAhead = monthsAhead;
        this.clock = clock;
    }

    /** Runs once at startup, where scheduling is turned on, and then every check interval. */
    @Scheduled(fixedDelayString = "${audit.partitions.check-interval:PT6H}")
    public void runOnSchedule() {
        try {
            createAhead();
            int dropped = dropExpired();
            if (dropped > 0) {
                log.info("audit partitions dropped={}", dropped);
            }
        } catch (RuntimeException e) {
            log.warn("Could not create or drop audit partitions; trying again at the next check", e);
        }
    }

    /** Makes sure this month and the next monthsAhead months have their partitions. */
    public void createAhead() {
        YearMonth month = YearMonth.from(clock.instant().atZone(ZoneOffset.UTC));
        for (int i = 0; i <= monthsAhead; i++) {
            ensureFor(month.plusMonths(i));
        }
    }

    /** Makes sure the month of the time has its partition. */
    public void ensureFor(Instant time) {
        ensureFor(YearMonth.from(time.atZone(ZoneOffset.UTC)));
    }

    /** True when the record's month is older than the keep time, so its partition is gone or about to go. */
    public boolean isPastKeepTime(Instant occurredAt) {
        return !end(YearMonth.from(occurredAt.atZone(ZoneOffset.UTC))).isAfter(cutoff());
    }

    /** Drops every partition whose whole month is older than the keep time, and returns how many it dropped. */
    public int dropExpired() {
        Instant cutoff = cutoff();
        int dropped = 0;
        for (String name : partitionNames()) {
            Matcher matcher = NAME.matcher(name);
            if (!matcher.matches()) {
                continue;
            }
            YearMonth month = YearMonth.of(Integer.parseInt(matcher.group(1)), Integer.parseInt(matcher.group(2)));
            if (!end(month).isAfter(cutoff)) {
                transaction.executeWithoutResult(status -> {
                    lock();
                    jdbc.execute("DROP TABLE IF EXISTS audit." + name);
                });
                known.remove(month);
                dropped++;
                log.info("Dropped audit partition {}: its records are older than {}", name, keepFor);
            }
        }
        return dropped;
    }

    /** The partitions there are now, by table name. */
    public List<String> partitionNames() {
        return jdbc.queryForList("""
                SELECT child.relname FROM pg_inherits
                JOIN pg_class parent ON parent.oid = pg_inherits.inhparent
                JOIN pg_class child ON child.oid = pg_inherits.inhrelid
                JOIN pg_namespace ON pg_namespace.oid = parent.relnamespace
                WHERE pg_namespace.nspname = 'audit' AND parent.relname = 'records'
                ORDER BY child.relname""", String.class);
    }

    private void ensureFor(YearMonth month) {
        if (known.contains(month)) {
            return;
        }
        String name = name(month);
        transaction.executeWithoutResult(status -> {
            lock();
            jdbc.execute("CREATE TABLE IF NOT EXISTS audit." + name + " PARTITION OF audit.records FOR VALUES FROM ('"
                    + BOUND.format(start(month).atOffset(ZoneOffset.UTC)) + "') TO ('"
                    + BOUND.format(end(month).atOffset(ZoneOffset.UTC)) + "')");
        });
        known.add(month);
    }

    private void lock() {
        jdbc.execute("SET LOCAL lock_timeout = '" + LOCK_TIMEOUT.toMillis() + "ms'");
        jdbc.queryForList(LOCK);
    }

    private Instant cutoff() {
        return clock.instant().minus(keepFor);
    }

    static String name(YearMonth month) {
        return "records_y%04dm%02d".formatted(month.getYear(), month.getMonthValue());
    }

    private static Instant start(YearMonth month) {
        return month.atDay(1).atStartOfDay(ZoneOffset.UTC).toInstant();
    }

    private static Instant end(YearMonth month) {
        return start(month.plusMonths(1));
    }
}
