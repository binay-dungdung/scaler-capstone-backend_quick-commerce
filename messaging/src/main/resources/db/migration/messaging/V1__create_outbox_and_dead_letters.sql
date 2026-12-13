-- Events written in the transaction of the change they are about, waiting for the relay to send them to Kafka.
-- position keeps the order they were written in, so the relay sends the events of one key in that order.
CREATE TABLE outbox_events (
    id             UUID         PRIMARY KEY,
    position       BIGSERIAL    NOT NULL UNIQUE,
    topic          VARCHAR(200) NOT NULL,
    message_key    VARCHAR(200) NOT NULL,
    event_type     VARCHAR(100) NOT NULL,
    payload        JSONB        NOT NULL,
    correlation_id UUID         NOT NULL,
    causation_id   UUID,
    occurred_at    TIMESTAMPTZ  NOT NULL,
    created_at     TIMESTAMPTZ  NOT NULL,
    published_at   TIMESTAMPTZ,
    attempts       INTEGER      NOT NULL DEFAULT 0,
    last_error     VARCHAR(500),
    failed_at      TIMESTAMPTZ,
    CONSTRAINT ck_outbox_events_attempts CHECK (attempts >= 0),
    CONSTRAINT ck_outbox_events_done_once CHECK (published_at IS NULL OR failed_at IS NULL)
);

-- The relay asks for events not sent and not given up on, in the order they were written.
CREATE INDEX ix_outbox_events_waiting ON outbox_events (position)
    WHERE published_at IS NULL AND failed_at IS NULL;

-- The cleanup asks for events sent long enough ago.
CREATE INDEX ix_outbox_events_published_at ON outbox_events (published_at) WHERE published_at IS NOT NULL;

-- One row per job that only one instance may run at a time. The instance whose lease has not run out runs it.
CREATE TABLE job_leases (
    name       VARCHAR(100) PRIMARY KEY,
    holder     VARCHAR(100),
    held_until TIMESTAMPTZ  NOT NULL
);

INSERT INTO job_leases (name, holder, held_until) VALUES ('outbox-relay', NULL, '-infinity');

-- Events a consumer has already acted on. Kafka can hand a consumer the same event more than once, so a consumer
-- inserts here in the transaction of its own change and skips the event when the row is already there.
CREATE TABLE processed_events (
    consumer     VARCHAR(100) NOT NULL,
    event_id     UUID         NOT NULL,
    processed_at TIMESTAMPTZ  NOT NULL,
    PRIMARY KEY (consumer, event_id)
);

-- The cleanup deletes rows older than Kafka keeps messages.
CREATE INDEX ix_processed_events_processed_at ON processed_events (processed_at);

-- Messages a consumer could not handle after all its retries. A platform admin looks at them and sends them again
-- once the cause is fixed. The same message reaching the dead-letter topic twice is kept once.
CREATE TABLE dead_letters (
    id               UUID         PRIMARY KEY,
    consumer         VARCHAR(100) NOT NULL,
    topic            VARCHAR(200) NOT NULL,
    topic_partition  INTEGER      NOT NULL,
    topic_offset     BIGINT       NOT NULL,
    message_key      VARCHAR(200),
    event_id         UUID,
    event_type       VARCHAR(100),
    payload          TEXT         NOT NULL,
    error            VARCHAR(1000) NOT NULL,
    failed_at        TIMESTAMPTZ  NOT NULL,
    replayed_at      TIMESTAMPTZ,
    replayed_by      UUID,
    CONSTRAINT uq_dead_letters_message UNIQUE (consumer, topic, topic_partition, topic_offset),
    CONSTRAINT ck_dead_letters_replayed CHECK ((replayed_at IS NULL) = (replayed_by IS NULL))
);

-- The admin list shows the ones not sent again yet, newest first.
CREATE INDEX ix_dead_letters_waiting ON dead_letters (failed_at DESC, id) WHERE replayed_at IS NULL;
