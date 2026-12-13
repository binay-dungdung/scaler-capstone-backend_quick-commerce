package com.binaydungdung.quickcommerce.audit.configs;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * keepFor: how long records are kept. A month's partition is dropped once the whole month is older than keepFor, so a
 * record is kept at least keepFor and at most a month longer. At least 30 days, so a typo cannot wipe the log.
 * partitions: every checkInterval each instance creates the partitions of this month and the next monthsAhead
 * months, and drops the ones past keepFor.
 */
@ConfigurationProperties("audit")
public record AuditProperties(Duration keepFor, Partitions partitions) {

    static final Duration MIN_KEEP_FOR = Duration.ofDays(30);

    public AuditProperties {
        keepFor = keepFor == null ? Duration.ofDays(400) : keepFor;
        partitions = partitions == null ? new Partitions(null, null) : partitions;
        if (keepFor.compareTo(MIN_KEEP_FOR) < 0) {
            throw new IllegalArgumentException("audit.keep-for must be at least " + MIN_KEEP_FOR.toDays() + " days");
        }
    }

    public record Partitions(Duration checkInterval, Integer monthsAhead) {

        public Partitions {
            checkInterval = checkInterval == null ? Duration.ofHours(6) : checkInterval;
            monthsAhead = monthsAhead == null ? 2 : monthsAhead;
            if (checkInterval.isNegative() || checkInterval.isZero()) {
                throw new IllegalArgumentException("audit.partitions.check-interval must be positive");
            }
            if (monthsAhead < 1 || monthsAhead > 12) {
                throw new IllegalArgumentException("audit.partitions.months-ahead must be between 1 and 12");
            }
        }
    }
}
