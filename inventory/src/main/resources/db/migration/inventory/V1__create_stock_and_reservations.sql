CREATE SCHEMA IF NOT EXISTS inventory;

-- One row per store and product, created when the first units arrive. Store and product ids point into other
-- modules' schemas, so there is no foreign key; the app checks both exist when stock is received. Available is
-- on_hand - reserved, and the check makes overselling impossible even if a bug in the app tried it.
CREATE TABLE inventory.stock
(
    id         UUID PRIMARY KEY,
    store_id   UUID        NOT NULL,
    product_id UUID        NOT NULL,
    on_hand    INTEGER     NOT NULL,
    reserved   INTEGER     NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT stock_store_product_key UNIQUE (store_id, product_id),
    CONSTRAINT stock_quantities_check CHECK (reserved >= 0 AND reserved <= on_hand)
);

-- Every change to stock, never updated or deleted. A write-off always has a reason, and only a write-off has one.
CREATE TABLE inventory.stock_movements
(
    id               UUID PRIMARY KEY,
    store_id         UUID        NOT NULL,
    product_id       UUID        NOT NULL,
    kind             VARCHAR(20) NOT NULL,
    quantity         INTEGER     NOT NULL,
    write_off_reason VARCHAR(20),
    reservation_id   UUID,
    created_at       TIMESTAMPTZ NOT NULL,
    CONSTRAINT stock_movements_kind_check
        CHECK (kind IN ('RECEIVED', 'WRITTEN_OFF', 'RESERVED', 'PICKED', 'RELEASED', 'EXPIRED')),
    CONSTRAINT stock_movements_quantity_check CHECK (quantity > 0),
    CONSTRAINT stock_movements_write_off_reason_check
        CHECK ((kind = 'WRITTEN_OFF') = (write_off_reason IS NOT NULL)
            AND (write_off_reason IS NULL OR write_off_reason IN ('DAMAGED', 'EXPIRED', 'LOST'))),
    CONSTRAINT stock_movements_reservation_check
        CHECK ((kind IN ('RESERVED', 'PICKED', 'RELEASED', 'EXPIRED')) = (reservation_id IS NOT NULL))
);

CREATE INDEX stock_movements_store_product_idx ON inventory.stock_movements (store_id, product_id, created_at);

-- A reservation is active until it ends once, as picked, released or expired.
CREATE TABLE inventory.reservations
(
    id         UUID PRIMARY KEY,
    store_id   UUID        NOT NULL,
    status     VARCHAR(20) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    ended_at   TIMESTAMPTZ,
    CONSTRAINT reservations_status_check CHECK (status IN ('ACTIVE', 'PICKED', 'RELEASED', 'EXPIRED')),
    CONSTRAINT reservations_ended_check CHECK ((status = 'ACTIVE') = (ended_at IS NULL)),
    CONSTRAINT reservations_expires_check CHECK (expires_at > created_at)
);

-- The expiry job looks only at active reservations, oldest hold first.
CREATE INDEX reservations_active_expires_idx ON inventory.reservations (expires_at) WHERE status = 'ACTIVE';

CREATE TABLE inventory.reservation_items
(
    reservation_id UUID    NOT NULL REFERENCES inventory.reservations (id) ON DELETE CASCADE,
    position       INTEGER NOT NULL,
    product_id     UUID    NOT NULL,
    quantity       INTEGER NOT NULL,
    PRIMARY KEY (reservation_id, position),
    CONSTRAINT reservation_items_product_key UNIQUE (reservation_id, product_id),
    CONSTRAINT reservation_items_quantity_check CHECK (quantity > 0)
);