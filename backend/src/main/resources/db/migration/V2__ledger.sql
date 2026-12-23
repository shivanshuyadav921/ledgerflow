CREATE TABLE ledger_accounts (
    id UUID PRIMARY KEY,
    code TEXT NOT NULL CHECK (code IN (
        'CUSTOMER_CLEARING',
        'MERCHANT_PAYABLE',
        'PAYMENT_CLEARING',
        'PLATFORM_CASH',
        'REFUND_PAYABLE',
        'FEE_REVENUE'
    )),
    normal_side TEXT NOT NULL CHECK (normal_side IN ('DEBIT', 'CREDIT')),
    merchant_id UUID NULL REFERENCES merchants(id),
    customer_id UUID NULL REFERENCES customers(id),
    currency CHAR(3) NOT NULL DEFAULT 'INR' CHECK (currency = 'INR'),
    balance_minor BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CHECK ((code <> 'MERCHANT_PAYABLE') OR (merchant_id IS NOT NULL AND customer_id IS NULL)),
    CHECK ((code <> 'CUSTOMER_CLEARING') OR (customer_id IS NOT NULL AND merchant_id IS NULL)),
    CHECK ((code IN ('MERCHANT_PAYABLE', 'CUSTOMER_CLEARING')) OR (merchant_id IS NULL AND customer_id IS NULL))
);

CREATE UNIQUE INDEX uq_ledger_platform_account
    ON ledger_accounts(code, currency)
    WHERE merchant_id IS NULL AND customer_id IS NULL;

CREATE UNIQUE INDEX uq_ledger_merchant_payable
    ON ledger_accounts(merchant_id, currency)
    WHERE code = 'MERCHANT_PAYABLE';

CREATE UNIQUE INDEX uq_ledger_customer_clearing
    ON ledger_accounts(customer_id, currency)
    WHERE code = 'CUSTOMER_CLEARING';

CREATE TABLE ledger_journals (
    id UUID PRIMARY KEY,
    journal_type TEXT NOT NULL CHECK (journal_type IN (
        'CAPTURE',
        'CAPTURE_PROVIDER',
        'FEE',
        'SETTLEMENT',
        'REFUND_ACCEPTED',
        'REFUND_COMPLETED_UNSETTLED',
        'REFUND_COMPLETED_SETTLED',
        'REFUND_ACCEPTED_REVERSAL'
    )),
    source_type TEXT NOT NULL CHECK (source_type IN ('PAYMENT', 'REFUND')),
    source_id UUID NOT NULL,
    currency CHAR(3) NOT NULL DEFAULT 'INR' CHECK (currency = 'INR'),
    posted_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (source_type, source_id, journal_type)
);

CREATE TABLE ledger_entries (
    id UUID PRIMARY KEY,
    journal_id UUID NOT NULL REFERENCES ledger_journals(id),
    account_id UUID NOT NULL REFERENCES ledger_accounts(id),
    debit_minor BIGINT NOT NULL DEFAULT 0 CHECK (debit_minor >= 0),
    credit_minor BIGINT NOT NULL DEFAULT 0 CHECK (credit_minor >= 0),
    currency CHAR(3) NOT NULL DEFAULT 'INR' CHECK (currency = 'INR'),
    posted_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CHECK ((debit_minor = 0) <> (credit_minor = 0))
);

CREATE INDEX idx_ledger_entries_account_posted ON ledger_entries(account_id, posted_at);
CREATE INDEX idx_ledger_entries_journal ON ledger_entries(journal_id);

-- Deferred constraint trigger: every journal must balance and have >= 2 entries
CREATE OR REPLACE FUNCTION check_balanced_journal()
RETURNS TRIGGER AS $$
DECLARE
    v_journal_id UUID;
    v_debit BIGINT;
    v_credit BIGINT;
    v_count INT;
BEGIN
    v_journal_id := COALESCE(NEW.journal_id, OLD.journal_id);

    SELECT COALESCE(SUM(debit_minor), 0),
           COALESCE(SUM(credit_minor), 0),
           COUNT(*)
    INTO v_debit, v_credit, v_count
    FROM ledger_entries
    WHERE journal_id = v_journal_id;

    IF v_count < 2 THEN
        RAISE EXCEPTION 'Journal % must have at least 2 entries (found %)', v_journal_id, v_count;
    END IF;

    IF v_debit <> v_credit OR v_debit <= 0 THEN
        RAISE EXCEPTION 'Journal % is unbalanced: debit=%, credit=%', v_journal_id, v_debit, v_credit;
    END IF;

    RETURN NULL;
END;
$$ LANGUAGE plpgsql;

CREATE CONSTRAINT TRIGGER trg_ledger_entries_balanced
AFTER INSERT OR UPDATE OR DELETE ON ledger_entries
DEFERRABLE INITIALLY DEFERRED
FOR EACH ROW EXECUTE FUNCTION check_balanced_journal();

CREATE TRIGGER trg_ledger_journals_immutable
BEFORE UPDATE OR DELETE ON ledger_journals
FOR EACH ROW EXECUTE FUNCTION reject_immutable_mutation();

CREATE TRIGGER trg_ledger_entries_immutable
BEFORE UPDATE OR DELETE ON ledger_entries
FOR EACH ROW EXECUTE FUNCTION reject_immutable_mutation();

-- Seed platform INR accounts with deterministic UUIDs
INSERT INTO ledger_accounts (id, code, normal_side, merchant_id, customer_id, currency, balance_minor)
VALUES
    ('01900000-0000-7000-8000-000000000001', 'PAYMENT_CLEARING', 'DEBIT', NULL, NULL, 'INR', 0),
    ('01900000-0000-7000-8000-000000000002', 'PLATFORM_CASH', 'DEBIT', NULL, NULL, 'INR', 0),
    ('01900000-0000-7000-8000-000000000003', 'REFUND_PAYABLE', 'CREDIT', NULL, NULL, 'INR', 0),
    ('01900000-0000-7000-8000-000000000004', 'FEE_REVENUE', 'CREDIT', NULL, NULL, 'INR', 0)
ON CONFLICT DO NOTHING;
