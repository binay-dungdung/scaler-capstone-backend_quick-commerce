CREATE SCHEMA IF NOT EXISTS payment;

-- The online payment of one order, taken by the payment gateway. Order and account ids point into other modules'
-- schemas, so there is no foreign key. paid_at and gateway_payment_id are set together when the gateway captures the
-- money, which can happen after the payment expired or was cancelled.
CREATE TABLE payment.payments
(
    id                  UUID PRIMARY KEY,
    order_id            UUID           NOT NULL,
    account_id          UUID           NOT NULL,
    amount              NUMERIC(10, 2) NOT NULL,
    currency            VARCHAR(3)     NOT NULL,
    status              VARCHAR(20)    NOT NULL,
    gateway_order_id    VARCHAR(100),
    gateway_payment_id  VARCHAR(100),
    failed_attempts     INTEGER        NOT NULL,
    last_failure_reason VARCHAR(200),
    created_at          TIMESTAMPTZ    NOT NULL,
    expires_at          TIMESTAMPTZ    NOT NULL,
    paid_at             TIMESTAMPTZ,
    ended_at            TIMESTAMPTZ,
    updated_at          TIMESTAMPTZ    NOT NULL,
    CONSTRAINT payments_order_key UNIQUE (order_id),
    CONSTRAINT payments_gateway_order_key UNIQUE (gateway_order_id),
    CONSTRAINT payments_gateway_payment_key UNIQUE (gateway_payment_id),
    CONSTRAINT payments_status_check CHECK (status IN ('PENDING', 'PAID', 'EXPIRED', 'CANCELLED')),
    CONSTRAINT payments_amount_check CHECK (amount > 0),
    CONSTRAINT payments_currency_check CHECK (currency ~ '^[A-Z]{3}$'),
    CONSTRAINT payments_capture_check CHECK ((paid_at IS NULL) = (gateway_payment_id IS NULL)),
    CONSTRAINT payments_paid_check CHECK (status <> 'PAID' OR paid_at IS NOT NULL),
    CONSTRAINT payments_ended_check CHECK ((status IN ('EXPIRED', 'CANCELLED')) = (ended_at IS NOT NULL)),
    CONSTRAINT payments_failed_attempts_check CHECK (failed_attempts >= 0),
    CONSTRAINT payments_expires_check CHECK (expires_at > created_at)
);

-- The expiry job looks for pending payments whose time ran out.
CREATE INDEX payments_pending_expires_idx ON payment.payments (expires_at) WHERE status = 'PENDING';

-- Ids of webhook events already handled. The gateway sends an event again until we answer 2xx, so the same event can
-- arrive more than once, even twice at the same moment.
CREATE TABLE payment.gateway_events
(
    event_id    VARCHAR(100) PRIMARY KEY,
    event_type  VARCHAR(50)  NOT NULL,
    received_at TIMESTAMPTZ  NOT NULL
);