-- Orders can be paid online. Such an order starts PAYMENT_PENDING, holding its units, until its payment is captured
-- (CONFIRMED) or runs out (CANCELLED).
ALTER TABLE ordering.orders
    DROP CONSTRAINT orders_status_check,
    ADD CONSTRAINT orders_status_check CHECK (status IN ('PAYMENT_PENDING', 'CONFIRMED', 'PICKING', 'PACKED',
                                                         'OUT_FOR_DELIVERY', 'DELIVERED', 'CANCELLED')),
    DROP CONSTRAINT orders_payment_method_check,
    ADD CONSTRAINT orders_payment_method_check CHECK (payment_method IN ('CASH_ON_DELIVERY', 'ONLINE')),
    ADD CONSTRAINT orders_payment_pending_check CHECK (status <> 'PAYMENT_PENDING' OR payment_method = 'ONLINE');

ALTER TABLE ordering.order_status_changes
    DROP CONSTRAINT order_status_changes_status_check,
    ADD CONSTRAINT order_status_changes_status_check CHECK (status IN ('PAYMENT_PENDING', 'CONFIRMED', 'PICKING',
                                                                       'PACKED', 'OUT_FOR_DELIVERY', 'DELIVERED',
                                                                       'CANCELLED'));
