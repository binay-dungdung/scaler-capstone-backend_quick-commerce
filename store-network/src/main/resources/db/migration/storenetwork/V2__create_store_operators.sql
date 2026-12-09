-- Which stores each store operator runs. An operator sees and changes the stock and orders of these stores only;
-- platform admins run every store without a row here. account_id points at identity.accounts, which this module does
-- not own, so there is no foreign key; taking STORE_OPERATOR from an account deletes its rows in the same transaction.
CREATE TABLE storenetwork.store_operators
(
    id          UUID        PRIMARY KEY,
    store_id    UUID        NOT NULL REFERENCES storenetwork.dark_stores (id) ON DELETE CASCADE,
    account_id  UUID        NOT NULL,
    assigned_by UUID        NOT NULL,
    assigned_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT store_operators_store_account_key UNIQUE (store_id, account_id)
);

-- Every store endpoint asks whether the caller runs the store; the unique constraint's index answers that. This one
-- finds the stores of one operator.
CREATE INDEX store_operators_account_idx ON storenetwork.store_operators (account_id);
