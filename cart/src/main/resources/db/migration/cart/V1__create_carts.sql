CREATE SCHEMA IF NOT EXISTS cart;

-- One cart per account. Account, store and product ids point into other modules' schemas, so there is no foreign
-- key; the app checks the store and product exist when an item is set.
CREATE TABLE cart.carts
(
    id         UUID PRIMARY KEY,
    account_id UUID        NOT NULL,
    store_id   UUID        NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT carts_account_key UNIQUE (account_id)
);

-- The cleanup deletes carts nobody has changed for a while, oldest first.
CREATE INDEX carts_updated_at_idx ON cart.carts (updated_at);

-- One row per product in a cart. Name, pack size and price are what the catalog had when the customer last set the
-- item. Every product allows at most 50 per order.
CREATE TABLE cart.cart_items
(
    cart_id      UUID           NOT NULL REFERENCES cart.carts (id) ON DELETE CASCADE,
    product_id   UUID           NOT NULL,
    product_name VARCHAR(150)   NOT NULL,
    pack_size    VARCHAR(50)    NOT NULL,
    quantity     INTEGER        NOT NULL,
    price_amount NUMERIC(10, 2) NOT NULL,
    currency     VARCHAR(3)     NOT NULL,
    added_at     TIMESTAMPTZ    NOT NULL,
    PRIMARY KEY (cart_id, product_id),
    CONSTRAINT cart_items_quantity_check CHECK (quantity BETWEEN 1 AND 50),
    CONSTRAINT cart_items_price_check CHECK (price_amount > 0),
    CONSTRAINT cart_items_currency_check CHECK (currency ~ '^[A-Z]{3}$')
);