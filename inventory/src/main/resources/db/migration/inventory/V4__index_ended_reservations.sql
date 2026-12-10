-- The reservation cleanup reads only ended reservations, oldest first. The index holds only those.
CREATE INDEX reservations_ended_at_idx ON inventory.reservations (ended_at) WHERE status <> 'ACTIVE';
