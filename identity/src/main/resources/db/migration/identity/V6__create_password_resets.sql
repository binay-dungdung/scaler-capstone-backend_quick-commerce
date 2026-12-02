CREATE TABLE password_resets (
     id         UUID        PRIMARY KEY,
     account_id UUID        NOT NULL,
     token_hash VARCHAR(64) NOT NULL,
     created_at TIMESTAMPTZ NOT NULL,
     expires_at TIMESTAMPTZ NOT NULL,
     used_at    TIMESTAMPTZ,
     CONSTRAINT fk_password_resets_account FOREIGN KEY (account_id) REFERENCES accounts (id) ON DELETE CASCADE,
     CONSTRAINT uq_password_resets_token_hash UNIQUE (token_hash),
     CONSTRAINT ck_password_resets_token_hash CHECK (char_length(token_hash) = 64),
     CONSTRAINT ck_password_resets_expires_at CHECK (expires_at > created_at)
);

-- One unused reset per account: asking again replaces it, so only the newest link works.
CREATE UNIQUE INDEX uq_password_resets_unused_account
    ON password_resets (account_id) WHERE used_at IS NULL;

CREATE INDEX ix_password_resets_expires_at ON password_resets (expires_at);