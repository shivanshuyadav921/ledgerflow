CREATE TABLE outbox_events (
    id UUID PRIMARY KEY,
    event_id UUID NOT NULL UNIQUE,
    payment_id UUID NOT NULL,
    sequence BIGINT NOT NULL,
    event_type TEXT NOT NULL,
    schema_version INT NOT NULL DEFAULT 1,
    correlation_id UUID NOT NULL,
    payload JSONB NOT NULL,
    publish_status TEXT NOT NULL DEFAULT 'PENDING' CHECK (publish_status IN ('PENDING', 'PUBLISHED', 'FAILED')),
    published_at TIMESTAMPTZ NULL,
    attempt_count INT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (payment_id, sequence)
);

CREATE INDEX idx_outbox_pending ON outbox_events(publish_status, created_at) WHERE publish_status = 'PENDING';

CREATE TABLE processed_events (
    consumer_name TEXT NOT NULL,
    event_id UUID NOT NULL,
    processed_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (consumer_name, event_id)
);

CREATE TRIGGER trg_processed_events_immutable
BEFORE UPDATE OR DELETE ON processed_events
FOR EACH ROW EXECUTE FUNCTION reject_immutable_mutation();

CREATE TABLE webhook_endpoints (
    id UUID PRIMARY KEY,
    merchant_id UUID NOT NULL REFERENCES merchants(id),
    url TEXT NOT NULL,
    secret_ciphertext BYTEA NOT NULL,
    secret_kid TEXT NOT NULL,
    secret_last4 TEXT NOT NULL,
    status TEXT NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'DISABLED', 'DEAD_LETTER')),
    event_types TEXT[] NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_webhook_endpoints_merchant ON webhook_endpoints(merchant_id);

CREATE TABLE webhook_deliveries (
    id UUID PRIMARY KEY,
    endpoint_id UUID NOT NULL REFERENCES webhook_endpoints(id),
    event_id UUID NOT NULL,
    attempt_no INT NOT NULL DEFAULT 1,
    response_code INT NULL,
    status TEXT NOT NULL CHECK (status IN ('PENDING', 'SUCCEEDED', 'FAILED', 'DEAD_LETTER')),
    next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    request_timestamp TIMESTAMPTZ NULL,
    payload JSONB NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (endpoint_id, event_id, attempt_no)
);

CREATE INDEX idx_webhook_deliveries_pending ON webhook_deliveries(status, next_attempt_at) WHERE status IN ('PENDING', 'FAILED');
CREATE UNIQUE INDEX uq_webhook_delivery_succeeded ON webhook_deliveries(endpoint_id, event_id) WHERE status = 'SUCCEEDED';
