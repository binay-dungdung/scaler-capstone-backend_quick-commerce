-- Receipts and write-offs say which store operator or platform admin recorded them. Rows written before this
-- migration have no recorded_by; a reservation's movements never have one, as the order made them.
ALTER TABLE inventory.stock_movements
    ADD COLUMN recorded_by UUID,
    ADD CONSTRAINT stock_movements_recorded_by_check
        CHECK (recorded_by IS NULL OR kind IN ('RECEIVED', 'WRITTEN_OFF'));

-- A product's movements are listed newest first, page by page.
DROP INDEX inventory.stock_movements_store_product_idx;
CREATE INDEX stock_movements_store_product_idx
    ON inventory.stock_movements (store_id, product_id, created_at DESC, id DESC);
