package com.binaydungdung.quickcommerce.audit.services;

import com.binaydungdung.quickcommerce.audit.api.AuditCursor;
import com.binaydungdung.quickcommerce.audit.api.AuditRecordDetails;
import com.binaydungdung.quickcommerce.audit.api.AuditRecordPage;
import com.binaydungdung.quickcommerce.audit.api.AuditSearch;
import com.binaydungdung.quickcommerce.audit.api.AuditService;
import com.binaydungdung.quickcommerce.audit.repositories.AuditRecordRepository;
import com.binaydungdung.quickcommerce.shared.audit.AuditRecorded;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Clock;
import java.util.List;

/**
 * Makes sure the record's month has its partition before inserting it. Reads one row more than the page size to know
 * whether there is a next page. Counts stored, repeated and too-old records in the metric audit.records.
 */
public class DefaultAuditService implements AuditService {

    private static final Logger log = LoggerFactory.getLogger(DefaultAuditService.class);

    private final AuditRecordRepository records;
    private final AuditPartitions partitions;
    private final Clock clock;
    private final Counter stored;
    private final Counter repeated;
    private final Counter tooOld;

    public DefaultAuditService(AuditRecordRepository records, AuditPartitions partitions, Clock clock,
                               MeterRegistry meters) {
        this.records = records;
        this.partitions = partitions;
        this.clock = clock;
        this.stored = meters.counter("audit.records", "result", "stored");
        this.repeated = meters.counter("audit.records", "result", "repeated");
        this.tooOld = meters.counter("audit.records", "result", "too-old");
    }

    @Override
    public boolean store(AuditRecorded record) {
        if (partitions.isPastKeepTime(record.occurredAt())) {
            log.warn("Audit record {} ({}) from {} is older than the keep time and was not stored", record.eventId(),
                    record.action(), record.occurredAt());
            tooOld.increment();
            return false;
        }
        partitions.ensureFor(record.occurredAt());
        boolean inserted = records.insertIfAbsent(record, clock.instant());
        (inserted ? stored : repeated).increment();
        return inserted;
    }

    @Override
    public AuditRecordPage search(AuditSearch search) {
        List<AuditRecordDetails> found = records.search(search, search.size() + 1);
        if (found.size() <= search.size()) {
            return new AuditRecordPage(found, null);
        }
        List<AuditRecordDetails> page = found.subList(0, search.size());
        AuditRecordDetails last = page.get(page.size() - 1);
        return new AuditRecordPage(page, new AuditCursor(last.occurredAt(), last.id()));
    }
}
