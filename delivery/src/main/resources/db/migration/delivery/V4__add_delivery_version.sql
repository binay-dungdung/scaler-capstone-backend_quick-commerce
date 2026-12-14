-- Goes up by one with every change to a delivery, and travels on the DeliveryStatusChanged event, so a reader that
-- gets an event twice or late can tell it is older than what it already has. Existing deliveries start at 0.
ALTER TABLE delivery.deliveries ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
