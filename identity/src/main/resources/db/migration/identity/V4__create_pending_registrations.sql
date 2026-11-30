CREATE TABLE pending_registrations (
    id            UUID         PRIMARY KEY,
    email         VARCHAR(254) NOT NULL,
    password_hash VARCHAR(100) NOT NULL,
    display_name  VARCHAR(100) NOT NULL,
    token_hash    VARCHAR(64)  NOT NULL,
    created_at    TIMESTAMPTZ  NOT NULL,
    expires_at    TIMESTAMPTZ  NOT NULL,
    confirmed_at  TIMESTAMPTZ,
    CONSTRAINT uq_pending_registrations_token_hash UNIQUE (token_hash),
    CONSTRAINT ck_pending_registrations_email_lower_case CHECK (email = lower(email)),
    CONSTRAINT ck_pending_registrations_token_hash CHECK (char_length(token_hash) = 64),
    CONSTRAINT ck_pending_registrations_expires_at CHECK (expires_at > created_at)
);

-- One unconfirmed registration per email: registering again replaces it, so only the newest link works.
CREATE UNIQUE INDEX uq_pending_registrations_unconfirmed_email
    ON pending_registrations (email) WHERE confirmed_at IS NULL;

CREATE INDEX ix_pending_registrations_expires_at ON pending_registrations (expires_at);