-- Money that goes back to the customer: the whole payment, once, when a paid order is cancelled or when the gateway
-- captured a payment after it had ended. A refund is saved in the transaction that decides it, and the refund job
-- sends it to the payment's gateway afterwards, so no refund is lost when the gateway is down or the app stops.
--
-- PENDING: not taken by the gateway yet; the job sends it at next_attempt_at.
-- PROCESSING: the gateway took it; its webhook says when the money arrived, and the job asks at next_attempt_at.
-- REFUNDED: the gateway says the money went back.
-- FAILED: the gateway refused it or could not pay it out; a person looks at it and can send it again. A refund the
-- gateway reported REFUNDED can still fail later, when the customer's bank sends the money back; it keeps refunded_at.
--
-- round counts the times the refund was sent afresh after it failed. It is part of the idempotency key and of what we
-- send to the gateway, so a retried refund is a new refund at the gateway, and events about the failed one are told
-- apart from events about the new one. attempts counts the job's calls and is what a job's write checks, so a job whose
-- claim ran out cannot write over a newer one.
CREATE TABLE payment.refunds
(
    id                 UUID PRIMARY KEY,
    payment_id         UUID           NOT NULL REFERENCES payment.payments (id),
    order_id           UUID           NOT NULL,
    amount             NUMERIC(10, 2) NOT NULL,
    currency           VARCHAR(3)     NOT NULL,
    reason             VARCHAR(20)    NOT NULL,
    status             VARCHAR(20)    NOT NULL,
    gateway            VARCHAR(20)    NOT NULL,
    gateway_payment_id VARCHAR(100)   NOT NULL,
    gateway_refund_id  VARCHAR(100),
    round              INTEGER        NOT NULL,
    attempts           INTEGER        NOT NULL,
    next_attempt_at    TIMESTAMPTZ,
    last_error         VARCHAR(500),
    failure_reason     VARCHAR(200),
    created_at         TIMESTAMPTZ    NOT NULL,
    updated_at         TIMESTAMPTZ    NOT NULL,
    refunded_at        TIMESTAMPTZ,
    failed_at          TIMESTAMPTZ,
    CONSTRAINT refunds_payment_key UNIQUE (payment_id),
    CONSTRAINT refunds_gateway_refund_key UNIQUE (gateway, gateway_refund_id),
    CONSTRAINT refunds_amount_check CHECK (amount > 0),
    CONSTRAINT refunds_currency_check CHECK (currency ~ '^[A-Z]{3}$'),
    CONSTRAINT refunds_reason_check CHECK (reason IN ('ORDER_CANCELLED', 'PAID_AFTER_END')),
    CONSTRAINT refunds_status_check CHECK (status IN ('PENDING', 'PROCESSING', 'REFUNDED', 'FAILED')),
    CONSTRAINT refunds_gateway_check CHECK (gateway IN ('SIMULATED', 'RAZORPAY', 'STRIPE')),
    CONSTRAINT refunds_round_check CHECK (round >= 1),
    CONSTRAINT refunds_attempts_check CHECK (attempts >= 0),
    CONSTRAINT refunds_due_check CHECK ((status IN ('PENDING', 'PROCESSING')) = (next_attempt_at IS NOT NULL)),
    CONSTRAINT refunds_gateway_refund_check CHECK (status NOT IN ('PROCESSING', 'REFUNDED')
        OR gateway_refund_id IS NOT NULL),
    CONSTRAINT refunds_refunded_check CHECK (status <> 'REFUNDED' OR refunded_at IS NOT NULL),
    CONSTRAINT refunds_failed_check CHECK ((status = 'FAILED') = (failed_at IS NOT NULL))
);

-- The refund job asks for refunds that are due, the longest waiting first.
CREATE INDEX refunds_due_idx ON payment.refunds (next_attempt_at) WHERE status IN ('PENDING', 'PROCESSING');

-- Admins list the failed refunds, the oldest first.
CREATE INDEX refunds_failed_idx ON payment.refunds (failed_at, id) WHERE status = 'FAILED';
