CREATE SCHEMA IF NOT EXISTS delivery;

-- A rider works out of one store, put there by someone who runs it. The account id is the key, so a rider is never
-- at two stores. A rider is OFF_DUTY until they start a shift and AVAILABLE while on one.
CREATE TABLE delivery.riders
(
    account_id        UUID PRIMARY KEY,
    store_id          UUID        NOT NULL,
    status            VARCHAR(20) NOT NULL,
    status_changed_at TIMESTAMPTZ NOT NULL,
    added_by          UUID        NOT NULL,
    added_at          TIMESTAMPTZ NOT NULL,
    CONSTRAINT riders_status_check CHECK (status IN ('OFF_DUTY', 'AVAILABLE'))
);

-- A store's riders, and later the available ones, longest waiting first.
CREATE INDEX riders_store_status_idx ON delivery.riders (store_id, status, status_changed_at);
