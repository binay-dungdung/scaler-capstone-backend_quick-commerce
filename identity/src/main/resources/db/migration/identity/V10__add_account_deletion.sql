-- A deleted account keeps its row, so the ids other modules and the audit log hold still point at something, but
-- nothing that names the person: no email, password, mobile number or roles, and a placeholder display name.
ALTER TABLE accounts
    ADD COLUMN deleted_at TIMESTAMPTZ,
    DROP CONSTRAINT ck_accounts_status,
    ADD CONSTRAINT ck_accounts_status CHECK (status IN ('ACTIVE', 'LOCKED', 'DELETED')),
    ADD CONSTRAINT ck_accounts_deleted_at CHECK ((status = 'DELETED') = (deleted_at IS NOT NULL)),
    ADD CONSTRAINT ck_accounts_deleted_keeps_nothing
        CHECK (status <> 'DELETED' OR (email IS NULL AND mobile_number IS NULL)),
    DROP CONSTRAINT ck_accounts_way_to_log_in,
    ADD CONSTRAINT ck_accounts_way_to_log_in
        CHECK (status = 'DELETED' OR email IS NOT NULL OR mobile_number IS NOT NULL);
