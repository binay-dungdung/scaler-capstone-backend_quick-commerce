package com.binaydungdung.quickcommerce.audit.api;

import com.binaydungdung.quickcommerce.shared.audit.AuditRecorded;

/**
 * Keeps the audit records other modules publish as {@link AuditRecorded} events, and lets platform admins search
 * them. Nothing else writes the records, and nothing changes or deletes one; whole months are dropped once they are
 * older than the keep time.
 */
public interface AuditService {

    /**
     * Stores the record unless it is stored already, and returns whether it stored it. A record older than the keep
     * time is not stored, since its month is gone or about to go.
     */
    boolean store(AuditRecorded record);

    AuditRecordPage search(AuditSearch search);
}
