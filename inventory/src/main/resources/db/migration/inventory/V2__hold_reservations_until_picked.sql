-- A placed order's units stay held until they are picked or released. Such a reservation has no expires_at, and the
-- expiry job, which looks for expires_at <= now, never ends it.
ALTER TABLE inventory.reservations ALTER COLUMN expires_at DROP NOT NULL;