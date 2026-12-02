CREATE SCHEMA IF NOT EXISTS catalog;

-- A category with no parent is a top-level category. Categories go two levels deep; the app checks that a parent is
-- top-level, because a CHECK constraint cannot look at another row.
CREATE TABLE catalog.categories
(
    id         UUID PRIMARY KEY,
    name       VARCHAR(100) NOT NULL,
    parent_id  UUID REFERENCES catalog.categories (id),
    active     BOOLEAN      NOT NULL,
    created_at TIMESTAMPTZ  NOT NULL,
    CONSTRAINT categories_not_own_parent_check CHECK (parent_id <> id)
);

-- No two categories under one parent, or two top-level categories, share a name in any letter case. A null parent is
-- treated as one value, so this holds for top-level categories too.
CREATE UNIQUE INDEX categories_name_key ON catalog.categories (parent_id, lower(name)) NULLS NOT DISTINCT;

CREATE INDEX categories_parent_idx ON catalog.categories (parent_id) WHERE parent_id IS NOT NULL;

-- Prices are in the currency's main unit with two decimals, such as 52.00 rupees. search_words holds the words of the
-- name and brand, kept up to date by Postgres, for searching by the start of each word.
CREATE TABLE catalog.products
(
    id            UUID PRIMARY KEY,
    name          VARCHAR(150)   NOT NULL,
    brand         VARCHAR(100),
    description   VARCHAR(2000),
    pack_size     VARCHAR(50)    NOT NULL,
    category_id   UUID           NOT NULL REFERENCES catalog.categories (id),
    mrp_amount    NUMERIC(10, 2) NOT NULL,
    price_amount  NUMERIC(10, 2) NOT NULL,
    currency      VARCHAR(3)     NOT NULL,
    max_per_order INTEGER        NOT NULL,
    active        BOOLEAN        NOT NULL,
    created_at    TIMESTAMPTZ    NOT NULL,
    search_words  TSVECTOR GENERATED ALWAYS AS (to_tsvector('simple', name || ' ' || coalesce(brand, ''))) STORED,
    CONSTRAINT products_price_check CHECK (price_amount > 0 AND price_amount <= mrp_amount),
    CONSTRAINT products_currency_check CHECK (currency ~ '^[A-Z]{3}$'),
    CONSTRAINT products_max_per_order_check CHECK (max_per_order BETWEEN 1 AND 50)
);

-- Listing a category reads its active products in name order, one page at a time.
CREATE INDEX products_active_category_name_idx
    ON catalog.products (category_id, lower(name), id)
    WHERE active;

CREATE INDEX products_active_search_idx
    ON catalog.products USING GIN (search_words)
    WHERE active;