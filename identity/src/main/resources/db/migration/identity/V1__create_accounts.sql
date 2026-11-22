CREATE TABLE accounts (
  id            UUID         PRIMARY KEY,
  email         VARCHAR(254) NOT NULL,
  password_hash VARCHAR(100) NOT NULL,
  display_name  VARCHAR(100) NOT NULL,
  status        VARCHAR(20)  NOT NULL,
  created_at    TIMESTAMPTZ  NOT NULL,
  CONSTRAINT uq_accounts_email UNIQUE (email),
  CONSTRAINT ck_accounts_email_lower_case CHECK (email = lower(email)),
  CONSTRAINT ck_accounts_status CHECK (status IN ('ACTIVE', 'LOCKED'))
);

CREATE TABLE account_roles (
   account_id UUID        NOT NULL REFERENCES accounts (id) ON DELETE CASCADE,
   role       VARCHAR(40) NOT NULL,
   PRIMARY KEY (account_id, role)
);