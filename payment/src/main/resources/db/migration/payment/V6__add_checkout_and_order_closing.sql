-- client_secret is what Stripe's checkout screen needs besides the PaymentIntent id. Stripe gives it when the
-- PaymentIntent is created, so it is kept with the payment for the app to read again later. Razorpay's and the simulated
-- gateway's orders have none.
--
-- gateway_order_closed_at is when the gateway order of an ended, unpaid payment was closed at its gateway, so that the
-- customer can no longer pay it. A payment ended before this change is closed too if it ended recently enough.
ALTER TABLE payment.payments
    ADD COLUMN client_secret           VARCHAR(200),
    ADD COLUMN gateway_order_closed_at TIMESTAMPTZ;

-- The closing job asks for ended, unpaid payments with a gateway order that is still open, the longest ended first.
CREATE INDEX payments_to_close_idx ON payment.payments (ended_at, id)
    WHERE status IN ('EXPIRED', 'CANCELLED') AND gateway_order_id IS NOT NULL AND paid_at IS NULL
        AND gateway_order_closed_at IS NULL;
