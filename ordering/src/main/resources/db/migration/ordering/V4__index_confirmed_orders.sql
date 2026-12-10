-- The backlog check reads only CONFIRMED orders, by when they were confirmed. An order's updated_at is when it moved
-- to its status, so for a CONFIRMED order it is when it was confirmed. The index holds only those orders.
CREATE INDEX orders_confirmed_updated_idx ON ordering.orders (updated_at, id) WHERE status = 'CONFIRMED';
