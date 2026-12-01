CREATE TABLE email_outbox (
    id              UUID         PRIMARY KEY,
    recipient       VARCHAR(254) NOT NULL,
    subject         VARCHAR(200) NOT NULL,
    body            TEXT,
    created_at      TIMESTAMPTZ  NOT NULL,
    next_attempt_at TIMESTAMPTZ  NOT NULL,
    attempts        INTEGER      NOT NULL DEFAULT 0,
    last_error      VARCHAR(500),
    failed_at       TIMESTAMPTZ,
    CONSTRAINT ck_email_outbox_attempts CHECK (attempts >= 0),
    -- The body is erased only when the outbox gives up on an email.
    CONSTRAINT ck_email_outbox_body CHECK (body IS NOT NULL OR failed_at IS NOT NULL)
);

-- The sender asks for emails that are due and not given up on, oldest first.
CREATE INDEX ix_email_outbox_due ON email_outbox (next_attempt_at) WHERE failed_at IS NULL;

-- The cleanup asks for emails that were given up on long enough ago.
CREATE INDEX ix_email_outbox_failed_at ON email_outbox (failed_at) WHERE failed_at IS NOT NULL;