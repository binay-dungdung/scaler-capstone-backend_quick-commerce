-- When a gateway was first asked to open an order for the payment. Ordering saves a payment in the same transaction
-- as its order and asks the gateway only after that commits, so a saved payment no longer means a gateway was asked.
-- Only the first call to start the payment skips looking for an order opened earlier. Payments made before this change
-- may have been sent to a gateway, so they count as asked.
ALTER TABLE payment.payments ADD COLUMN first_gateway_call_at TIMESTAMPTZ;

UPDATE payment.payments SET first_gateway_call_at = created_at;
