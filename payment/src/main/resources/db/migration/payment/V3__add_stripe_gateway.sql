-- Payments can be held by Stripe too.
ALTER TABLE payment.payments
    DROP CONSTRAINT payments_gateway_check,
    ADD CONSTRAINT payments_gateway_check CHECK (gateway IN ('SIMULATED', 'RAZORPAY', 'STRIPE'));
