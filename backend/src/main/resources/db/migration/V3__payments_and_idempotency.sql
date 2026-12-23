CREATE TABLE orders (
    id UUID PRIMARY KEY,
    merchant_id UUID NOT NULL REFERENCES merchants(id),
    customer_id UUID NOT NULL REFERENCES customers(id),
    amount_minor BIGINT NOT NULL CHECK (amount_minor > 0),
    currency CHAR(3) NOT NULL DEFAULT 'INR' CHECK (currency = 'INR'),
    status TEXT NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN', 'PAID', 'CANCELLED')),
    merchant_order_ref TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (merchant_id, merchant_order_ref)
);

CREATE INDEX idx_orders_merchant_created ON orders(merchant_id, created_at DESC);

CREATE TABLE settlements (
    id UUID PRIMARY KEY,
    run_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    payment_count INT NOT NULL DEFAULT 0,
    total_minor BIGINT NOT NULL DEFAULT 0,
    status TEXT NOT NULL DEFAULT 'COMPLETED' CHECK (status IN ('COMPLETED', 'FAILED')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE payments (
    id UUID PRIMARY KEY,
    merchant_id UUID NOT NULL REFERENCES merchants(id),
    customer_id UUID NOT NULL REFERENCES customers(id),
    order_id UUID NOT NULL UNIQUE REFERENCES orders(id),
    amount_minor BIGINT NOT NULL CHECK (amount_minor > 0),
    authorized_amount_minor BIGINT NULL,
    captured_amount_minor BIGINT NULL,
    currency CHAR(3) NOT NULL DEFAULT 'INR' CHECK (currency = 'INR'),
    status TEXT NOT NULL CHECK (status IN (
        'CREATED', 'PENDING', 'AUTHORIZED', 'DECLINED', 'FAILED',
        'CANCELLED', 'CAPTURED', 'SETTLED', 'REFUND_PENDING',
        'PARTIALLY_REFUNDED', 'REFUNDED'
    )),
    status_before_refund TEXT NULL,
    version INT NOT NULL DEFAULT 0,
    capture_method TEXT NOT NULL CHECK (capture_method IN ('automatic', 'manual')),
    authorization_expires_at TIMESTAMPTZ NULL,
    settled_at TIMESTAMPTZ NULL,
    settlement_id UUID NULL REFERENCES settlements(id),
    correlation_id UUID NOT NULL,
    cancelled_reason TEXT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_payments_merchant_created ON payments(merchant_id, created_at DESC);
CREATE INDEX idx_payments_authorized_expiry ON payments(status, authorization_expires_at) WHERE status = 'AUTHORIZED';
CREATE INDEX idx_payments_unsettled ON payments(settled_at) WHERE settled_at IS NULL;
CREATE INDEX idx_payments_customer ON payments(customer_id);

CREATE TABLE payment_attempts (
    id UUID PRIMARY KEY,
    payment_id UUID NOT NULL REFERENCES payments(id),
    kind TEXT NOT NULL CHECK (kind IN ('AUTHORIZE', 'CAPTURE', 'REFUND', 'STATUS_QUERY')),
    status TEXT NOT NULL CHECK (status IN ('STARTED', 'SUCCEEDED', 'DECLINED', 'FAILED', 'UNKNOWN')),
    provider_reference TEXT NULL,
    provider_idempotency_key TEXT NOT NULL UNIQUE,
    request_payload JSONB NOT NULL DEFAULT '{}'::jsonb,
    response_payload JSONB NULL,
    error_code TEXT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_payment_attempts_payment_created ON payment_attempts(payment_id, created_at);
CREATE INDEX idx_payment_attempts_unknown ON payment_attempts(status) WHERE status = 'UNKNOWN';

CREATE TABLE payment_state_history (
    id UUID PRIMARY KEY,
    payment_id UUID NOT NULL REFERENCES payments(id),
    from_status TEXT NULL,
    to_status TEXT NOT NULL,
    reason TEXT NULL,
    actor_type TEXT NOT NULL CHECK (actor_type IN ('USER', 'API_KEY', 'WORKER', 'SYSTEM')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_payment_state_history_payment ON payment_state_history(payment_id, created_at);

CREATE TABLE idempotency_records (
    id UUID PRIMARY KEY,
    merchant_id UUID NULL REFERENCES merchants(id),
    operation TEXT NOT NULL,
    idempotency_key TEXT NOT NULL,
    request_hash TEXT NOT NULL,
    status TEXT NOT NULL CHECK (status IN ('IN_PROGRESS', 'COMPLETED', 'FAILED')),
    resource_id UUID NULL,
    response_status INT NULL,
    response_body JSONB NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    locked_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (merchant_id, operation, idempotency_key)
);

CREATE INDEX idx_idempotency_in_progress ON idempotency_records(status, locked_at) WHERE status = 'IN_PROGRESS';
