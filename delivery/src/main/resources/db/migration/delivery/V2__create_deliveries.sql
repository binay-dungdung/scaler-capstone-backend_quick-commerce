-- A rider carrying an order is ON_DELIVERY from the moment it is given to them until they deliver it. The rider's
-- last reported location is kept for the customer to follow the order.
ALTER TABLE delivery.riders
    DROP CONSTRAINT riders_status_check,
    ADD CONSTRAINT riders_status_check CHECK (status IN ('OFF_DUTY', 'AVAILABLE', 'ON_DELIVERY')),
    ADD COLUMN last_latitude  DOUBLE PRECISION,
    ADD COLUMN last_longitude DOUBLE PRECISION,
    ADD COLUMN located_at     TIMESTAMPTZ,
    ADD CONSTRAINT riders_location_check
        CHECK ((last_latitude IS NULL) = (last_longitude IS NULL) AND (last_latitude IS NULL) = (located_at IS NULL));

-- One delivery per packed order, keyed by the order id. It waits for a rider, is given to one, is picked up and is
-- delivered. rider_id is set from the moment a rider is given the order and never changes once it is picked up.
CREATE TABLE delivery.deliveries
(
    order_id     UUID PRIMARY KEY,
    store_id     UUID        NOT NULL,
    status       VARCHAR(20) NOT NULL,
    rider_id     UUID,
    packed_at    TIMESTAMPTZ NOT NULL,
    assigned_at  TIMESTAMPTZ,
    picked_up_at TIMESTAMPTZ,
    delivered_at TIMESTAMPTZ,
    CONSTRAINT deliveries_status_check
        CHECK (status IN ('WAITING_FOR_RIDER', 'ASSIGNED', 'PICKED_UP', 'DELIVERED')),
    CONSTRAINT deliveries_rider_check
        CHECK ((status = 'WAITING_FOR_RIDER') = (rider_id IS NULL) AND (rider_id IS NULL) = (assigned_at IS NULL)),
    CONSTRAINT deliveries_picked_up_check
        CHECK ((status IN ('PICKED_UP', 'DELIVERED')) = (picked_up_at IS NOT NULL)),
    CONSTRAINT deliveries_delivered_check CHECK ((status = 'DELIVERED') = (delivered_at IS NOT NULL))
);

-- A rider carries one order at a time.
CREATE UNIQUE INDEX deliveries_active_rider_idx ON delivery.deliveries (rider_id)
    WHERE status IN ('ASSIGNED', 'PICKED_UP');

-- The orders waiting for a rider at a store, the earliest packed first.
CREATE INDEX deliveries_waiting_idx ON delivery.deliveries (store_id, packed_at)
    WHERE status = 'WAITING_FOR_RIDER';

-- A store's deliveries that are not done yet.
CREATE INDEX deliveries_store_active_idx ON delivery.deliveries (store_id, packed_at)
    WHERE status <> 'DELIVERED';
