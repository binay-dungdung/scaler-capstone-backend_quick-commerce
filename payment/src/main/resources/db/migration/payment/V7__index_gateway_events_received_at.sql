-- The event cleanup deletes the oldest events first, by when they arrived.
CREATE INDEX gateway_events_received_at_idx ON payment.gateway_events (received_at);
