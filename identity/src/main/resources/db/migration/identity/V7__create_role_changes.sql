-- Every role given to or taken from an account, and by whom, so that who could do what and since when can be
-- answered later. Rows are only ever added. changed_by is the platform admin who made the change; there is no
-- foreign key on it, so the history stays when that admin's account is deleted.
CREATE TABLE role_changes (
    id         UUID        PRIMARY KEY,
    account_id UUID        NOT NULL,
    role       VARCHAR(40) NOT NULL,
    change     VARCHAR(10) NOT NULL,
    changed_by UUID        NOT NULL,
    changed_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT fk_role_changes_account FOREIGN KEY (account_id) REFERENCES accounts (id) ON DELETE CASCADE,
    CONSTRAINT ck_role_changes_change CHECK (change IN ('GRANTED', 'REVOKED'))
);

CREATE INDEX ix_role_changes_account_changed_at ON role_changes (account_id, changed_at DESC, id DESC);
