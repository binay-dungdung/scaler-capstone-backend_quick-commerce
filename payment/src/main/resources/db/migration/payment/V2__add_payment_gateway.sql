-- Each payment records the gateway that holds its gateway order, so that its webhook events, the expiry check and
-- refunds go to that gateway. It is null, like gateway_order_id, while no gateway could be reached. Every payment made
-- before this change went to the simulated gateway.
ALTER TABLE payment.payments ADD COLUMN gateway VARCHAR(20);

UPDATE payment.payments SET gateway = 'SIMULATED' WHERE gateway_order_id IS NOT NULL;

ALTER TABLE payment.payments
    ADD CONSTRAINT payments_gateway_check CHECK (gateway IN ('SIMULATED', 'RAZORPAY')),
    ADD CONSTRAINT payments_gateway_order_check CHECK ((gateway IS NULL) = (gateway_order_id IS NULL));

-- Order and payment ids are unique only within one gateway.
ALTER TABLE payment.payments
    DROP CONSTRAINT payments_gateway_order_key,
    DROP CONSTRAINT payments_gateway_payment_key,
    ADD CONSTRAINT payments_gateway_order_key UNIQUE (gateway, gateway_order_id),
    ADD CONSTRAINT payments_gateway_payment_key UNIQUE (gateway, gateway_payment_id);

-- Event ids are unique only within one gateway too.
ALTER TABLE payment.gateway_events ADD COLUMN gateway VARCHAR(20);

UPDATE payment.gateway_events SET gateway = 'SIMULATED';

ALTER TABLE payment.gateway_events
    ALTER COLUMN gateway SET NOT NULL,
    DROP CONSTRAINT gateway_events_pkey,
    ADD CONSTRAINT gateway_events_pkey PRIMARY KEY (gateway, event_id);