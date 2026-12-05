CREATE SCHEMA IF NOT EXISTS ordering;

-- A customer's cart at today's prices, with its units held by one inventory reservation until expires_at. Account,
-- store, product and reservation ids point into other modules' schemas, so there is no foreign key.
CREATE TABLE ordering.checkouts
(
    id             UUID PRIMARY KEY,
    account_id     UUID             NOT NULL,
    store_id       UUID             NOT NULL,
    reservation_id UUID             NOT NULL,
    status         VARCHAR(20)      NOT NULL,
    address_text   VARCHAR(300)     NOT NULL,
    latitude       DOUBLE PRECISION NOT NULL,
    longitude      DOUBLE PRECISION NOT NULL,
    created_at     TIMESTAMPTZ      NOT NULL,
    expires_at     TIMESTAMPTZ      NOT NULL,
    ended_at       TIMESTAMPTZ,
    CONSTRAINT checkouts_status_check CHECK (status IN ('OPEN', 'ORDERED', 'REPLACED')),
    CONSTRAINT checkouts_ended_check CHECK ((status = 'OPEN') = (ended_at IS NULL)),
    CONSTRAINT checkouts_expires_check CHECK (expires_at > created_at),
    CONSTRAINT checkouts_latitude_check CHECK (latitude BETWEEN -90 AND 90),
    CONSTRAINT checkouts_longitude_check CHECK (longitude BETWEEN -180 AND 180)
);

-- At most one open checkout per account, so one customer never holds units for two checkouts at once.
CREATE UNIQUE INDEX checkouts_one_open_per_account ON ordering.checkouts (account_id) WHERE status = 'OPEN';

-- The cleanup deletes checkouts older than a day, oldest first.
CREATE INDEX checkouts_created_at_idx ON ordering.checkouts (created_at);

CREATE TABLE ordering.checkout_items
(
    checkout_id  UUID           NOT NULL REFERENCES ordering.checkouts (id) ON DELETE CASCADE,
    position     INTEGER        NOT NULL,
    product_id   UUID           NOT NULL,
    product_name VARCHAR(150)   NOT NULL,
    pack_size    VARCHAR(50)    NOT NULL,
    quantity     INTEGER        NOT NULL,
    price_amount NUMERIC(10, 2) NOT NULL,
    currency     VARCHAR(3)     NOT NULL,
    PRIMARY KEY (checkout_id, position),
    CONSTRAINT checkout_items_product_key UNIQUE (checkout_id, product_id),
    CONSTRAINT checkout_items_quantity_check CHECK (quantity BETWEEN 1 AND 50),
    CONSTRAINT checkout_items_price_check CHECK (price_amount > 0),
    CONSTRAINT checkout_items_currency_check CHECK (currency ~ '^[A-Z]{3}$')
);

-- A checkout becomes at most one order, which takes over its reservation. Orders are never deleted.
CREATE TABLE ordering.orders
(
    id             UUID PRIMARY KEY,
    account_id     UUID             NOT NULL,
    store_id       UUID             NOT NULL,
    checkout_id    UUID             NOT NULL,
    reservation_id UUID             NOT NULL,
    status         VARCHAR(20)      NOT NULL,
    payment_method VARCHAR(20)      NOT NULL,
    address_text   VARCHAR(300)     NOT NULL,
    latitude       DOUBLE PRECISION NOT NULL,
    longitude      DOUBLE PRECISION NOT NULL,
    placed_at      TIMESTAMPTZ      NOT NULL,
    updated_at     TIMESTAMPTZ      NOT NULL,
    CONSTRAINT orders_checkout_key UNIQUE (checkout_id),
    CONSTRAINT orders_reservation_key UNIQUE (reservation_id),
    CONSTRAINT orders_status_check
        CHECK (status IN ('CONFIRMED', 'PICKING', 'PACKED', 'OUT_FOR_DELIVERY', 'DELIVERED', 'CANCELLED')),
    CONSTRAINT orders_payment_method_check CHECK (payment_method IN ('CASH_ON_DELIVERY')),
    CONSTRAINT orders_latitude_check CHECK (latitude BETWEEN -90 AND 90),
    CONSTRAINT orders_longitude_check CHECK (longitude BETWEEN -180 AND 180)
);

-- A customer's orders, newest first.
CREATE INDEX orders_account_placed_idx ON ordering.orders (account_id, placed_at DESC, id DESC);

-- A store's orders with one status, oldest first.
CREATE INDEX orders_store_status_placed_idx ON ordering.orders (store_id, status, placed_at, id);

CREATE TABLE ordering.order_items
(
    order_id     UUID           NOT NULL REFERENCES ordering.orders (id),
    position     INTEGER        NOT NULL,
    product_id   UUID           NOT NULL,
    product_name VARCHAR(150)   NOT NULL,
    pack_size    VARCHAR(50)    NOT NULL,
    quantity     INTEGER        NOT NULL,
    price_amount NUMERIC(10, 2) NOT NULL,
    currency     VARCHAR(3)     NOT NULL,
    PRIMARY KEY (order_id, position),
    CONSTRAINT order_items_product_key UNIQUE (order_id, product_id),
    CONSTRAINT order_items_quantity_check CHECK (quantity BETWEEN 1 AND 50),
    CONSTRAINT order_items_price_check CHECK (price_amount > 0),
    CONSTRAINT order_items_currency_check CHECK (currency ~ '^[A-Z]{3}$')
);

-- Every status an order had, oldest first. Rows are only ever added.
CREATE TABLE ordering.order_status_changes
(
    order_id   UUID        NOT NULL REFERENCES ordering.orders (id),
    position   INTEGER     NOT NULL,
    status     VARCHAR(20) NOT NULL,
    changed_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (order_id, position),
    CONSTRAINT order_status_changes_status_check
        CHECK (status IN ('CONFIRMED', 'PICKING', 'PACKED', 'OUT_FOR_DELIVERY', 'DELIVERED', 'CANCELLED'))
);