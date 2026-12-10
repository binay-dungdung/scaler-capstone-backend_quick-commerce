-- Once an order is packed, the rider carrying it moves it to OUT_FOR_DELIVERY and DELIVERED. changed_by is the
-- rider's account.
ALTER TABLE ordering.order_status_changes
    DROP CONSTRAINT order_status_changes_source_check,
    ADD CONSTRAINT order_status_changes_source_check CHECK (source IN ('CUSTOMER', 'STORE', 'RIDER', 'PAYMENT'));
