package com.binaydungdung.quickcommerce.audit.api;

import java.util.List;

/** One page of records, newest first. next is null on the last page. */
public record AuditRecordPage(List<AuditRecordDetails> records, AuditCursor next) {

    public AuditRecordPage {
        records = List.copyOf(records);
    }
}
