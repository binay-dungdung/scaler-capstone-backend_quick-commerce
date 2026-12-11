-- A mobile number is stored only once its owner has typed in a code sent to it, so a number on an account is always
-- verified. One number belongs to at most one account. An account signed up with a number alone has no email and no
-- password, so it needs its number to log in.
ALTER TABLE accounts
    ALTER COLUMN email DROP NOT NULL,
    ALTER COLUMN password_hash DROP NOT NULL,
    ADD COLUMN mobile_number             VARCHAR(16),
    ADD COLUMN mobile_number_verified_at TIMESTAMPTZ,
    ADD CONSTRAINT uq_accounts_mobile_number UNIQUE (mobile_number),
    ADD CONSTRAINT ck_accounts_mobile_number CHECK (mobile_number ~ '^\+[1-9][0-9]{7,14}$'),
    ADD CONSTRAINT ck_accounts_mobile_number_verified
        CHECK ((mobile_number IS NULL) = (mobile_number_verified_at IS NULL)),
    ADD CONSTRAINT ck_accounts_email_and_password CHECK ((email IS NULL) = (password_hash IS NULL)),
    ADD CONSTRAINT ck_accounts_way_to_log_in CHECK (email IS NOT NULL OR mobile_number IS NOT NULL);

-- A LOGIN code belongs to a number, not an account: whoever has the phone logs in to the account that holds the number
-- when the code is used, or signs up if none does. An ADD_MOBILE_NUMBER code belongs to the account that asked for it.
CREATE TABLE otp_codes (
    id            UUID        PRIMARY KEY,
    account_id    UUID,
    purpose       VARCHAR(20) NOT NULL,
    mobile_number VARCHAR(16) NOT NULL,
    code_hash     VARCHAR(64) NOT NULL,
    created_at    TIMESTAMPTZ NOT NULL,
    expires_at    TIMESTAMPTZ NOT NULL,
    wrong_tries   INTEGER     NOT NULL DEFAULT 0,
    ended_at      TIMESTAMPTZ,
    end_reason    VARCHAR(20),
    CONSTRAINT fk_otp_codes_account FOREIGN KEY (account_id) REFERENCES accounts (id) ON DELETE CASCADE,
    CONSTRAINT ck_otp_codes_purpose CHECK (purpose IN ('LOGIN', 'ADD_MOBILE_NUMBER')),
    CONSTRAINT ck_otp_codes_account CHECK ((purpose = 'LOGIN') = (account_id IS NULL)),
    CONSTRAINT ck_otp_codes_code_hash CHECK (char_length(code_hash) = 64),
    CONSTRAINT ck_otp_codes_expires_at CHECK (expires_at > created_at),
    CONSTRAINT ck_otp_codes_wrong_tries CHECK (wrong_tries >= 0),
    CONSTRAINT ck_otp_codes_end_reason CHECK (end_reason IN ('USED', 'REPLACED', 'TOO_MANY_TRIES')),
    CONSTRAINT ck_otp_codes_ended CHECK ((ended_at IS NULL) = (end_reason IS NULL))
);

-- One code that can still be used per number for login, and per account for adding a number: asking again ends the
-- old one, so only the newest works. Only ADD_MOBILE_NUMBER codes have an account, so the indexes and queries tell the
-- purposes apart by account_id.
CREATE UNIQUE INDEX uq_otp_codes_live_login
    ON otp_codes (mobile_number) WHERE account_id IS NULL AND ended_at IS NULL;
CREATE UNIQUE INDEX uq_otp_codes_live_add_mobile_number
    ON otp_codes (account_id) WHERE ended_at IS NULL;

-- Counting the codes a number or an account asked for in the last hour, ended ones included.
CREATE INDEX ix_otp_codes_login_created_at ON otp_codes (mobile_number, created_at) WHERE account_id IS NULL;
CREATE INDEX ix_otp_codes_account_created_at ON otp_codes (account_id, created_at) WHERE account_id IS NOT NULL;

CREATE INDEX ix_otp_codes_expires_at ON otp_codes (expires_at);
