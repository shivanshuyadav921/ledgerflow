CREATE TABLE notifications (
    id UUID PRIMARY KEY,
    merchant_id UUID NULL REFERENCES merchants(id),
    event_id UUID NOT NULL,
    event_type TEXT NOT NULL,
    title TEXT NOT NULL,
    message TEXT NOT NULL,
    read_at TIMESTAMPTZ NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_notifications_merchant_created ON notifications(merchant_id, created_at DESC);

-- Explicit privileges for ledgerflow_app role when present
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'ledgerflow_app') THEN
        GRANT USAGE ON SCHEMA public TO ledgerflow_app;

        -- Immutable / append-only tables: SELECT, INSERT only
        GRANT SELECT, INSERT ON ledger_journals, ledger_entries, audit_logs, processed_events TO ledgerflow_app;

        -- Standard operational tables: SELECT, INSERT, UPDATE (no DELETE)
        GRANT SELECT, INSERT, UPDATE ON
            merchants, customers, users, api_keys,
            ledger_accounts, orders, settlements, payments,
            payment_attempts, payment_state_history, idempotency_records,
            refunds, outbox_events, webhook_endpoints, webhook_deliveries,
            notifications
        TO ledgerflow_app;

        -- Session rotation table: DELETE allowed
        GRANT SELECT, INSERT, UPDATE, DELETE ON refresh_tokens TO ledgerflow_app;
    END IF;
END
$$;
