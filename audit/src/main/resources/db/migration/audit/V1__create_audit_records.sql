-- One row per audited action: who did what to which thing, when, and from where. Rows are only ever added. The table
-- is split into one partition per calendar month (UTC) of occurred_at, so the months older than the keep time are
-- dropped whole instead of deleted row by row. The app creates the partitions, ahead of time and when a record needs
-- one; a record with no partition for its month would fail to insert, so there is no default partition to hide that.
-- The key holds occurred_at because Postgres needs the partition column in every unique key of a partitioned table;
-- the same event always has the same occurred_at, so a record Kafka hands over twice is still stored once.
CREATE TABLE records (
    id          UUID         NOT NULL,
    occurred_at TIMESTAMPTZ  NOT NULL,
    recorded_at TIMESTAMPTZ  NOT NULL,
    action      VARCHAR(60)  NOT NULL,
    actor_type  VARCHAR(10)  NOT NULL,
    actor_id    UUID,
    target_type VARCHAR(30)  NOT NULL,
    target_id   VARCHAR(100) NOT NULL,
    details     JSONB        NOT NULL,
    ip_address  VARCHAR(45),
    user_agent  VARCHAR(300),
    CONSTRAINT pk_records PRIMARY KEY (occurred_at, id),
    CONSTRAINT ck_records_actor_type CHECK (actor_type IN ('ACCOUNT', 'SYSTEM')),
    CONSTRAINT ck_records_actor_id CHECK ((actor_type = 'ACCOUNT') = (actor_id IS NOT NULL)),
    CONSTRAINT ck_records_details CHECK (jsonb_typeof(details) = 'object')
) PARTITION BY RANGE (occurred_at);

-- What one account did, newest first.
CREATE INDEX ix_records_actor ON records (actor_id, occurred_at DESC, id DESC) WHERE actor_id IS NOT NULL;

-- What was done to one thing, newest first.
CREATE INDEX ix_records_target ON records (target_type, target_id, occurred_at DESC, id DESC);

-- Every record of one action, newest first.
CREATE INDEX ix_records_action ON records (action, occurred_at DESC, id DESC);

-- Every record, newest first, for a search with no other filter.
CREATE INDEX ix_records_occurred_at ON records (occurred_at DESC, id DESC);

-- A record cannot be changed or deleted, even by a bug or a hand-written statement. Dropping a whole month's
-- partition is a change to the table itself, which no row trigger sees, so the keep time still works.
CREATE FUNCTION refuse_record_change() RETURNS trigger
    LANGUAGE plpgsql AS
$$
BEGIN
    RAISE EXCEPTION 'audit records cannot be changed or deleted' USING ERRCODE = 'insufficient_privilege';
END;
$$;

CREATE TRIGGER tr_records_append_only
    BEFORE UPDATE OR DELETE ON records
    FOR EACH ROW EXECUTE FUNCTION refuse_record_change();
