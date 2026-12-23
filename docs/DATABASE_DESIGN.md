# Database design

PostgreSQL 18.7. Flyway owns schema. Hibernate `ddl-auto=validate`. UUIDv7 preferred for time-ordered primary keys (`uuid` type). Timestamps: `timestamptz`. Money: `bigint` paise + `char(3)` currency.

Locked posting rules: [DEVELOPMENT_LOG.md](DEVELOPMENT_LOG.md).

## Roles

| Role | Use | Privileges |
| --- | --- | --- |
| `ledgerflow_migrate` | Flyway | Owns objects; CREATE/ALTER; GRANT |
| `ledgerflow_app` | API and workers | CONNECT, USAGE on schema; DML as below |

App DML:

- Most tables: SELECT, INSERT, UPDATE.
- `ledger_journals`, `ledger_entries`: **SELECT, INSERT only**.
- `ledger_accounts`: SELECT, INSERT, UPDATE (balances only; app still must not delete).
- No DELETE on financial tables except `refresh_tokens` (rotation) and similar session rows.

Init script (phase 1/3): create both roles; database owned by migrate; `REVOKE` default public; `GRANT` explicit.

## ER diagram

```mermaid
erDiagram
  merchants ||--o{ users : employs
  merchants ||--o{ customers : has
  merchants ||--o{ api_keys : issues
  merchants ||--o{ orders : sells
  merchants ||--o{ payments : receives
  merchants ||--o{ webhook_endpoints : registers
  merchants ||--o{ ledger_accounts : payable
  users ||--o{ refresh_tokens : holds
  customers ||--o{ orders : places
  customers ||--o{ payments : pays
  customers ||--o{ ledger_accounts : clearing
  orders ||--o| payments : funded_by
  payments ||--o{ payment_attempts : tries
  payments ||--o{ payment_state_history : traces
  payments ||--o{ refunds : refunds
  payments ||--o{ outbox_events : emits
  payments }o--o| settlements : settled_in
  refunds ||--o{ ledger_journals : posts
  payments ||--o{ ledger_journals : posts
  ledger_accounts ||--o{ ledger_entries : lines
  ledger_journals ||--|{ ledger_entries : contains
  webhook_endpoints ||--o{ webhook_deliveries : logs
  idempotency_records }o--o| merchants : scoped
  processed_events }o--|| outbox_events : dedupes
  audit_logs }o--o| users : actor

  merchants {
    uuid id PK
    text name
    int fee_bps
    char currency
    text status
  }
  users {
    uuid id PK
    uuid merchant_id FK
    text email
    text password_hash
    text role
  }
  refresh_tokens {
    uuid id PK
    uuid user_id FK
    text token_hash
    timestamptz expires_at
    timestamptz revoked_at
    uuid replaced_by
  }
  customers {
    uuid id PK
    uuid merchant_id FK
    text email
    text name
  }
  api_keys {
    uuid id PK
    uuid merchant_id FK
    text prefix
    text key_hash
    text status
  }
  orders {
    uuid id PK
    uuid merchant_id FK
    uuid customer_id FK
    bigint amount_minor
    char currency
    text status
  }
  payments {
    uuid id PK
    uuid merchant_id FK
    uuid customer_id FK
    uuid order_id FK
    bigint amount_minor
    bigint authorized_amount_minor
    bigint captured_amount_minor
    char currency
    text status
    int version
    timestamptz settled_at
    text status_before_refund
  }
  payment_attempts {
    uuid id PK
    uuid payment_id FK
    text kind
    text status
    text provider_reference
    text provider_idempotency_key
  }
  payment_state_history {
    uuid id PK
    uuid payment_id FK
    text from_status
    text to_status
  }
  refunds {
    uuid id PK
    uuid payment_id FK
    uuid merchant_id FK
    bigint amount_minor
    text status
  }
  ledger_accounts {
    uuid id PK
    text code
    uuid merchant_id FK
    uuid customer_id FK
    bigint balance_minor
    char currency
  }
  ledger_journals {
    uuid id PK
    text journal_type
    text source_type
    uuid source_id
  }
  ledger_entries {
    uuid id PK
    uuid journal_id FK
    uuid account_id FK
    bigint debit_minor
    bigint credit_minor
  }
  settlements {
    uuid id PK
    timestamptz run_at
    int payment_count
  }
  idempotency_records {
    uuid id PK
    uuid merchant_id FK
    text operation
    text idempotency_key
    text request_hash
    text status
  }
  outbox_events {
    uuid id PK
    uuid payment_id FK
    bigint sequence
    text event_type
    text publish_status
  }
  processed_events {
    text consumer_name
    uuid event_id
  }
  webhook_endpoints {
    uuid id PK
    uuid merchant_id FK
    text url
    bytea secret_ciphertext
  }
  webhook_deliveries {
    uuid id PK
    uuid endpoint_id FK
    uuid event_id
    text status
  }
  audit_logs {
    uuid id PK
    uuid actor_user_id FK
    text action
    text resource_type
    uuid resource_id
  }
```

## Table catalog

Conventions: `created_at timestamptz not null default now()`, `id uuid primary key`. Check constraints listed; add indexes as specified.

### users

| Column | Type | Notes |
| --- | --- | --- |
| id | uuid PK | |
| merchant_id | uuid NULL FK merchants | NULL for ADMIN and platform SUPPORT |
| email | citext | unique |
| password_hash | text | Argon2id |
| role | text | `ADMIN`, `MERCHANT`, `CUSTOMER`, `SUPPORT` |
| customer_id | uuid NULL FK customers | required when role=CUSTOMER |
| status | text | `ACTIVE`, `DISABLED` |
| created_at | timestamptz | |

Checks: role in enum; `(role = 'CUSTOMER') = (customer_id IS NOT NULL)`; MERCHANT requires `merchant_id`.

### refresh_tokens

| Column | Type | Notes |
| --- | --- | --- |
| id | uuid PK | |
| user_id | uuid FK users | |
| token_hash | text unique | hash of opaque refresh |
| expires_at | timestamptz | |
| revoked_at | timestamptz NULL | |
| replaced_by | uuid NULL | rotation chain |
| created_at | timestamptz | |

Index: `(user_id, expires_at)`.

### merchants

| Column | Type | Notes |
| --- | --- | --- |
| id | uuid PK | |
| name | text | |
| fee_bps | int | `>= 0`, `<= 10000` |
| currency | char(3) | default `INR` |
| status | text | `ACTIVE`, `SUSPENDED` |
| created_at | timestamptz | |

### customers

Unique `(merchant_id, email)`. Index `(merchant_id, created_at desc)`.

### api_keys

| Column | Type | Notes |
| --- | --- | --- |
| prefix | text unique | public lookup `lf_live_xxxx` |
| key_hash | text | SHA-256 or HMAC of full secret |
| name | text | |
| status | text | `ACTIVE`, `REVOKED` |
| last_used_at | timestamptz NULL | |
| revoked_at | timestamptz NULL | |

Plaintext shown once at creation; never stored.

### orders

| Column | Type | Notes |
| --- | --- | --- |
| merchant_id | uuid | |
| customer_id | uuid | |
| amount_minor | bigint | `> 0` |
| currency | char(3) | |
| status | text | `OPEN`, `PAID`, `CANCELLED` |
| merchant_order_ref | text | unique `(merchant_id, merchant_order_ref)` |

### payments

| Column | Type | Notes |
| --- | --- | --- |
| merchant_id, customer_id, order_id | uuid | order unique → at most one successful payment per order (unique `order_id` where status not FAILED/DECLINED/CANCELLED — implement as partial unique index on `order_id` WHERE status not in terminal-failure set, or unique `order_id` and only one payment row per order) |
| amount_minor | bigint | `> 0` |
| authorized_amount_minor | bigint NULL | |
| captured_amount_minor | bigint NULL | full capture = amount_minor |
| currency | char(3) | |
| status | text | see SPEC §5 |
| status_before_refund | text NULL | |
| version | int | optimistic lock, default 0 |
| capture_method | text | `automatic`, `manual` |
| authorization_expires_at | timestamptz NULL | |
| settled_at | timestamptz NULL | independent of status |
| settlement_id | uuid NULL FK settlements | |
| correlation_id | uuid | |
| cancelled_reason | text NULL | |

**Resolution on one payment per order:** unique `payments.order_id` (one payment row). Retries are `payment_attempts`, not extra payments. Idempotent POST returns the same payment.

Indexes: `(merchant_id, created_at desc)`, `(status, authorization_expires_at)` where AUTHORIZED, `(settled_at)` nulls for settlement job, `(customer_id)`.

### payment_attempts

| Column | Type | Notes |
| --- | --- | --- |
| payment_id | uuid | |
| kind | text | `AUTHORIZE`, `CAPTURE`, `REFUND`, `STATUS_QUERY` |
| status | text | `STARTED`, `SUCCEEDED`, `DECLINED`, `FAILED`, `UNKNOWN` |
| provider_reference | text NULL | |
| provider_idempotency_key | text unique | every provider call |
| request_payload | jsonb | redacted |
| response_payload | jsonb NULL | |
| error_code | text NULL | |

Index: `(payment_id, created_at)`, `(status)` where UNKNOWN.

### payment_state_history

`from_status` nullable on first insert. `to_status` not null. `reason` text. `actor_type` (`USER`, `API_KEY`, `WORKER`, `SYSTEM`).

### refunds

| Column | Type | Notes |
| --- | --- | --- |
| payment_id, merchant_id | uuid | |
| amount_minor | bigint | `> 0` |
| currency | char(3) | |
| status | text | `PENDING`, `COMPLETED`, `FAILED` |
| failure_reason | text NULL | |
| provider_reference | text NULL | |

Application enforces pending+completed ≤ captured under payment row lock. Optional deferred constraint later; v1 is application + tests.

### ledger_accounts

| Column | Type | Notes |
| --- | --- | --- |
| code | text | `CUSTOMER_CLEARING`, `MERCHANT_PAYABLE`, `PAYMENT_CLEARING`, `PLATFORM_CASH`, `REFUND_PAYABLE`, `FEE_REVENUE` |
| merchant_id | uuid NULL | required for MERCHANT_PAYABLE |
| customer_id | uuid NULL | required for CUSTOMER_CLEARING |
| currency | char(3) | |
| balance_minor | bigint | signed, default 0 |

Uniques:

- one `PLATFORM_CASH` / `PAYMENT_CLEARING` / `REFUND_PAYABLE` / `FEE_REVENUE` per currency (partial unique on `(code, currency)` where merchant_id and customer_id are null).
- one `MERCHANT_PAYABLE` per `(merchant_id, currency)`.
- one `CUSTOMER_CLEARING` per `(customer_id, currency)`.

### ledger_journals

| Column | Type | Notes |
| --- | --- | --- |
| journal_type | text | see ARCHITECTURE |
| source_type | text | `PAYMENT`, `REFUND` |
| source_id | uuid | |
| currency | char(3) | |
| posted_at | timestamptz | |

Unique `(source_type, source_id, journal_type)`.

### ledger_entries

| Column | Type | Notes |
| --- | --- | --- |
| journal_id | uuid | |
| account_id | uuid | |
| debit_minor | bigint | `>= 0` |
| credit_minor | bigint | `>= 0` |
| currency | char(3) | |

Checks: `(debit_minor = 0) <> (credit_minor = 0)` XOR — exactly one side positive. At least two entries per journal (enforced by deferred trigger together with balance).

Index: `(account_id, posted_at)` — use journal `posted_at` via join or denormalize `posted_at` on entry (denormalize `posted_at timestamptz` for recon queries).

### settlements

Batch metadata: `id`, `run_at`, `payment_count`, `total_minor`, `status`. Payments reference `settlement_id`.

### idempotency_records

Unique `(merchant_id, operation, key)` **permanent** (not dropped at expiry).

| Column | Type | Notes |
| --- | --- | --- |
| operation | text | `METHOD path` |
| idempotency_key | text | header |
| request_hash | text | hex SHA-256 |
| status | text | `IN_PROGRESS`, `COMPLETED`, `FAILED` |
| resource_id | uuid NULL | |
| response_status | int NULL | |
| response_body | jsonb NULL | |
| expires_at | timestamptz | created_at + 24h |
| locked_at | timestamptz | claim time |

Index: `(status, locked_at)` where IN_PROGRESS for recon.

### outbox_events

| Column | Type | Notes |
| --- | --- | --- |
| event_id | uuid unique | payload id |
| payment_id | uuid | partition key |
| sequence | bigint | unique `(payment_id, sequence)` |
| event_type | text | |
| schema_version | int | |
| correlation_id | uuid | |
| payload | jsonb | |
| publish_status | text | `PENDING`, `PUBLISHED`, `FAILED` |
| published_at | timestamptz NULL | |
| attempt_count | int | |

Index: `(publish_status, created_at)` partial PENDING.

### processed_events

PK `(consumer_name, event_id)`. `processed_at`. No update of payload.

### webhook_endpoints

| Column | Type | Notes |
| --- | --- | --- |
| url | text | https only (check) |
| secret_ciphertext | bytea | AES-GCM / envelope from env key |
| secret_kid | text | key id |
| status | text | `ACTIVE`, `DISABLED`, `DEAD_LETTER` |
| event_types | text[] | |

### webhook_deliveries

| Column | Type | Notes |
| --- | --- | --- |
| endpoint_id | uuid | |
| event_id | uuid | unique `(endpoint_id, event_id)` replay protection at rest |
| attempt_no | int | |
| response_code | int NULL | |
| status | text | `PENDING`, `SUCCEEDED`, `FAILED`, `DEAD_LETTER` |
| next_attempt_at | timestamptz | |
| request_timestamp | timestamptz | signed timestamp |

Unique `(endpoint_id, event_id, attempt_no)`.

### audit_logs

Append-only. App INSERT/SELECT; revoke UPDATE/DELETE like ledger. `actor_user_id`, `actor_api_key_id`, `role`, `action`, `resource_type`, `resource_id`, `merchant_id`, `ip`, `user_agent`, `payload jsonb` (no secrets).

## Database enforcement (phase 3)

1. **Balanced journal** — `CONSTRAINT TRIGGER` on `ledger_entries` `DEFERRABLE INITIALLY DEFERRED`: at commit, for each affected `journal_id`, `SUM(debit_minor) = SUM(credit_minor)` and `SUM(debit_minor) > 0` and at least two rows. Otherwise `RAISE EXCEPTION`.
2. **Immutability** — `BEFORE UPDATE OR DELETE` on `ledger_journals` and `ledger_entries` → exception. Same on `audit_logs` and `processed_events` (delete allowed only for ops replay documented later — v1 no delete).
3. **Privileges** — migrate role owns; app cannot UPDATE/DELETE ledger journals/entries even if Hibernate is misconfigured.
4. **Duplicate posting** — unique `(source_type, source_id, journal_type)`.

Hibernate entities for journals/entries are insert-only (`@Immutable` plus no setters for persisted fields).

## Transaction boundaries (application)

| Operation | Single DB transaction includes |
| --- | --- |
| Idempotency claim | insert idempotency IN_PROGRESS + insert payment CREATED |
| Capture apply | payment row lock, status+history, three journals+entries+balances, outbox |
| Refund accept | payment lock, refund row, cap check, REFUND_ACCEPTED journal, outbox |
| Consumer | insert processed_events + webhook_deliveries (or other effect) |

Provider HTTP is **outside** those transactions.

## Invariants (tests)

- Per journal: debits = credits.
- `ledger_accounts.balance_minor` = sum(debit) − sum(credit) or credit − debit according to account class — **define as signed: balance_minor += credit − debit for liability/income, += debit − credit for asset**. Implementation: store a `normal_side` on the account (`DEBIT` or `CREDIT`) and apply `+debit -credit` for DEBIT-normal and `+credit -debit` for CREDIT-normal. Recon job uses the same function.
- Pending+completed refund amounts ≤ captured.
- No two CAPTURE journals for one payment.
