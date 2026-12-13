-- Goes up by one with every change to a stock row. Read copies, such as the search index, keep the version they
-- hold for each store and product and skip a change that is not newer, so a late or repeated event never brings back
-- an old in-stock state.
ALTER TABLE inventory.stock ADD COLUMN version BIGINT NOT NULL DEFAULT 0;

-- Rebuilding the search index reads every store's stock of a page of products.
CREATE INDEX stock_product_idx ON inventory.stock (product_id);
