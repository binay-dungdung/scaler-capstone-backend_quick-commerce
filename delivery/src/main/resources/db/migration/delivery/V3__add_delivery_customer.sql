-- The customer whose order it is, so the delivery module can tell whether a caller may follow a delivery without
-- asking the ordering module. That lets the tracking server answer on its own.
ALTER TABLE delivery.deliveries ADD COLUMN customer_id UUID;

-- Deliveries made before this column existed take the customer from their order. The orders table is in every real
-- database, where the ordering schema is migrated first; the delivery module's own tests migrate this schema alone and
-- have no deliveries yet.
DO $$
BEGIN
    IF to_regclass('ordering.orders') IS NOT NULL THEN
        UPDATE delivery.deliveries d
        SET customer_id = o.account_id
        FROM ordering.orders o
        WHERE o.id = d.order_id;
    END IF;
END
$$;

ALTER TABLE delivery.deliveries ALTER COLUMN customer_id SET NOT NULL;
