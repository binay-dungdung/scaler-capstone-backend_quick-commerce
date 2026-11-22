CREATE TABLE sessions (
    id           UUID         PRIMARY KEY,
    account_id   UUID         NOT NULL,
    user_agent   VARCHAR(512),
    ip_address   VARCHAR(45),
    created_at   TIMESTAMPTZ  NOT NULL,
    last_used_at TIMESTAMPTZ  NOT NULL,
    revoked_at   TIMESTAMPTZ,
    CONSTRAINT fk_sessions_account FOREIGN KEY (account_id) REFERENCES accounts (id) ON DELETE CASCADE,
    CONSTRAINT ck_sessions_last_used_at CHECK (last_used_at >= created_at)
);

CREATE INDEX ix_sessions_account_id ON sessions (account_id);

CREATE TABLE refresh_tokens (
    id                   UUID        PRIMARY KEY,
    account_id           UUID        NOT NULL,
    session_id           UUID        NOT NULL,
    token_hash           VARCHAR(64) NOT NULL,
    issued_at            TIMESTAMPTZ NOT NULL,
    expires_at           TIMESTAMPTZ NOT NULL,
    revoked              BOOLEAN     NOT NULL,
    replaced_by_token_id UUID,
    CONSTRAINT fk_refresh_tokens_account FOREIGN KEY (account_id) REFERENCES accounts (id) ON DELETE CASCADE,
    CONSTRAINT fk_refresh_tokens_session FOREIGN KEY (session_id) REFERENCES sessions (id) ON DELETE CASCADE,
    CONSTRAINT uq_refresh_tokens_token_hash UNIQUE (token_hash),
    CONSTRAINT ck_refresh_tokens_token_hash CHECK (char_length(token_hash) = 64),
    CONSTRAINT ck_refresh_tokens_expires_at CHECK (expires_at > issued_at),
    CONSTRAINT ck_refresh_tokens_replaced_means_revoked CHECK (replaced_by_token_id IS NULL OR revoked)
);

CREATE INDEX ix_refresh_tokens_session_id ON refresh_tokens (session_id);
CREATE INDEX ix_refresh_tokens_account_id ON refresh_tokens (account_id);