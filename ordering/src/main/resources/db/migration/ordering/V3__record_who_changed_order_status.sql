-- Every status change says who made it: the customer, someone running the store, or the order's payment. changed_by
-- is the customer's or the store staff's account; a payment has none. Rows written before this migration have no
-- source, except the two whose source is certain: the first row, written when the customer placed the order, and an
-- online order's CONFIRMED, which only its payment can make.
ALTER TABLE ordering.order_status_changes
    ADD COLUMN source     VARCHAR(20),
    ADD COLUMN changed_by UUID,
    ADD CONSTRAINT order_status_changes_source_check CHECK (source IN ('CUSTOMER', 'STORE', 'PAYMENT')),
    ADD CONSTRAINT order_status_changes_changed_by_check
        CHECK (source IS NULL OR (source = 'PAYMENT') = (changed_by IS NULL));

UPDATE ordering.order_status_changes change
SET source     = 'CUSTOMER',
    changed_by = orders.account_id
FROM ordering.orders orders
WHERE change.order_id = orders.id
  AND change.position = 0;

UPDATE ordering.order_status_changes change
SET source = 'PAYMENT'
FROM ordering.orders orders
WHERE change.order_id = orders.id
  AND orders.payment_method = 'ONLINE'
  AND change.status = 'CONFIRMED';
