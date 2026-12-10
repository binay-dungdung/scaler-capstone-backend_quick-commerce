-- When a confirmed order should arrive: the moment it was confirmed plus the store's estimate then. Orders confirmed
-- before this migration, and orders that are not confirmed yet, have none.
ALTER TABLE ordering.orders
    ADD COLUMN promised_by TIMESTAMPTZ;
