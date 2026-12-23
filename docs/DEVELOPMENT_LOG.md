# Development log

## Phase 0 — 2026-12-23

### Repository assessment

Inspected `C:\Users\shiva\OneDrive\Desktop\ledgerFlow\ledgerflow`.

| Observation | Evidence |
| --- | --- |
| Git repository exists | `.git` present |
| No commits | `git status`: “No commits yet on master” |
| No application or docs | Root contained only `.git` |
| `AGENTS.md` and `docs/SPEC.md` missing | Spec existed only in the chat that started phase 0 |

There was nothing to reverse-engineer. Phase 0 created the design set listed in [TODO.md](TODO.md). **No Java, TypeScript, Compose, or Makefile was added.** A clone cannot run the product; [README.md](../README.md) states that explicitly.

### Version check

Pins, sources, and support windows: [VERSIONS.md](VERSIONS.md). Highlights:

- Spec asked for Spring Boot **4.1 or newer**. Latest stable on 2026-12-23 is **4.2.1** (OSS until 2027-12-31). Boot 4.1.4 OSS ends ~2027-07. New project uses 4.2.1.
- Spring Boot 4 renamed the web starter to `spring-boot-starter-webmvc`.
- Kafka broker **4.4.0** matches Boot 4.2.1 managed `kafka.version` **4.4.0**.
- Flyway **12.11.0** is what the Boot BOM manages. Do not override to Flyway 13.
- PostgreSQL **18.7** (not `latest`, which tracks 19). Redis **8.12.2**.

---

## Spec ambiguities, flaws, and locked resolutions

These resolutions are **normative**. Later phases implement them; they do not re-litigate them.

### Accounting

#### A1. Capture is two journals, not one net posting

The spec’s two capture rows net to `Dr PAYMENT_CLEARING / Cr MERCHANT_PAYABLE`. CUSTOMER_CLEARING is an intra-transaction wash.

**Resolution:** Post both journals. Types `CAPTURE` and `CAPTURE_PROVIDER` share `source_type=PAYMENT` and `source_id=payment_id`. Unique `(source_type, source_id, journal_type)` allows both. Fee is a third journal `FEE` in the **same database transaction**.

#### A2. When is the fee posted?

Spec table lists Fee separately. Unclear if fee posts on authorize, capture, or settlement.

**Resolution:** Fee posts with capture (same transaction as A1). Authorization has no ledger. Settlement does not recompute the fee. Basis points are stored on the merchant (`fee_bps`). Rounding: integer paise, `RoundingMode.HALF_UP`. Fee is never reversed on refund.

#### A3. MERCHANT_PAYABLE going negative is correct

Example: capture 10000 paise, fee 200 bps → fee 200, payable credit 9800. Full refund accepted debits payable 10000 → balance **−200** (merchant owes the platform the kept fee). UI must show the signed balance. No hidden clamp to zero.

#### A4. Settlement vs refund status (state-machine hole)

Spec §5: `CAPTURED → SETTLED | REFUND_PENDING` and `SETTLED → REFUND_PENDING`. There is **no** `REFUND_PENDING → SETTLED`. Spec also says settlement is stored as `settled_at`, **independent of refund status**.

If a refund starts before the batch job, status can never become `SETTLED`, but money can still settle.

**Resolution:**

- `settled_at` is the source of truth for “has the provider receivable been turned into cash?”
- The settlement job always sets `settled_at` when it posts `SETTLEMENT`.
- Status becomes `SETTLED` **only if** current status is `CAPTURED`.
- If status is `REFUND_PENDING`, `PARTIALLY_REFUNDED`, or `REFUNDED`, leave status unchanged.

#### A5. Settlement amount “net of completed refunds”

**Resolution:** One `SETTLEMENT` journal per payment (`source_type=PAYMENT`, `journal_type=SETTLEMENT`). Amount = remaining `PAYMENT_CLEARING` credit for that payment’s capture (captured amount minus completed **unsettled** refunds, which already credited `PAYMENT_CLEARING`). Pending refunds are **not** netted (they have not completed). After `settled_at` is set, later completed refunds use `REFUND_COMPLETED_SETTLED` (`Cr PLATFORM_CASH`).

A `settlements` row records the batch run; each payment still has its own journal for idempotency.

#### A6. Refund completed path depends on `settled_at`, not status `SETTLED`

**Resolution:** “Settled payment” means `payments.settled_at IS NOT NULL`. “Unsettled” means it is null. Do not use payment status for this branch.

#### A7. Refund failed reversal

**Resolution:** Journal type `REFUND_ACCEPTED_REVERSAL`: debit `REFUND_PAYABLE`, credit `MERCHANT_PAYABLE`, same amount as the original `REFUND_ACCEPTED`. Source is the refund id. Unique key prevents double reversal.

#### A8. Account cardinality

**Resolution:**

| Code | Cardinality | Normal balance |
| --- | --- | --- |
| CUSTOMER_CLEARING | one per customer | asset (usually ~0 after capture pair) |
| MERCHANT_PAYABLE | one per merchant | liability (signed) |
| PAYMENT_CLEARING | one platform account (INR) | asset |
| PLATFORM_CASH | one platform account | asset |
| REFUND_PAYABLE | one platform account | liability |
| FEE_REVENUE | one platform account | income |

Customers are **merchant-scoped**. Two merchants never share a customer row or a CUSTOMER_CLEARING account.

#### A9. Currency and units

**Resolution:** Amounts are `BIGINT` paise. `currency CHAR(3)` on money-bearing tables, default `INR`, check `= 'INR'` until multi-currency exists. No `NUMERIC` money.

#### A10. Authorization hold

**Resolution:** `payments.authorized_amount_minor` + status `AUTHORIZED`. No ledger rows. Capture amount must equal authorized amount. Expired auth → `CANCELLED` with reason `AUTHORIZATION_EXPIRED`.

#### A11. Lock order

**Resolution:** `SELECT … FROM ledger_accounts WHERE id IN (…) ORDER BY id FOR UPDATE`. Never lock in request order.

#### A12. Unique posting key vs multiple refunds

Several refunds per payment would collide if `source_id` were the payment id for `REFUND_ACCEPTED`.

**Resolution:** Refund journals use `source_type=REFUND`, `source_id=refund_id`. Capture/fee/settlement use `source_type=PAYMENT`, `source_id=payment_id`.

#### A13. Platform vs merchant PAYMENT_CLEARING

Spec says PAYMENT_CLEARING is “receivable from provider”. One platform clearing account is enough for a single mock provider and one currency.

#### A14. Reversals on the ledger UI

Spec frontend mentions reversals. The only specified reversal is refund-failed of refund-accepted. There is no general “void a journal” API.

**Resolution:** Reversal is a **new** balanced journal with its own `journal_type`. Original rows stay immutable.

### Payment state machine

#### P1. CREATED vs PENDING

Unclear whether `POST /payments` lands in `CREATED` or `PENDING`.

**Resolution:** Insert `CREATED` in tx1 (with idempotency claim). Transition to `PENDING` when the attempt row is `STARTED` and the provider call begins. Terminal without a call: `CREATED → CANCELLED`.

#### P2. Auto-capture

The 100-key test uses automatic capture.

**Resolution:** `POST /payments` body includes `capture_method=automatic|manual`. Automatic: after `AUTHORIZED`, immediately capture (second provider call, second idempotency key derived as `{key}:capture` internally, still one merchant Idempotency-Key for the HTTP request). One HTTP request → one payment, one capture, capture+provider+fee journals.

#### P3. FAILED vs DECLINED vs UNKNOWN

**Resolution:**

- Attempt `DECLINED` + payment `DECLINED`: provider said no.
- Attempt `FAILED` + payment `FAILED`: provider confirmed not processed (or explicit failure).
- Attempt `UNKNOWN`: timeout or unreadable outcome. **Payment status does not change.** Mutating APIs return 409 `PAYMENT_ATTEMPT_UNKNOWN` until reconciliation.

Timeout modes of the mock: `timeout_processed` (status API later says succeeded) and `timeout_not_processed` (status API later says no).

#### P4. Conflicting operations during UNKNOWN

**Resolution:** Capture, cancel, refund, and a second authorize are rejected until the attempt is resolved. Read APIs still work.

#### P5. History and locking

**Resolution:** `payments.version` (optimistic). Transitions also `SELECT … FOR UPDATE` on the payment row for financial mutations. Every transition inserts `payment_state_history`.

#### P6. PARTIALLY_REFUNDED → REFUNDED

The table only allows `PARTIALLY_REFUNDED → REFUND_PENDING`. Completing the remaining amount therefore goes `PARTIALLY_REFUNDED → REFUND_PENDING → REFUNDED`. That extra hop is required by the spec; do not add a shortcut.

#### P7. Previous state on refund failure

**Resolution:** `payments.status_before_refund` set when entering `REFUND_PENDING`. On all pending refunds failing (or the sole pending refund failing) with no completed refunds, restore that status. If some refunds already completed, go to `PARTIALLY_REFUNDED` (or `REFUNDED` if completed sum equals captured — should not happen on failure of a pending remainder). Precise restore:

- If sum(completed) == 0: restore `status_before_refund` (`CAPTURED` or `SETTLED`).
- If 0 < sum(completed) < captured: `PARTIALLY_REFUNDED`.
- Never restore to `REFUND_PENDING` when no refunds remain pending.

#### P8. Several pending refunds vs one REFUND_PENDING

**Resolution:** Payment status is `REFUND_PENDING` whenever `count(refunds where status=PENDING) > 0`. Completing one of several pending refunds leaves status `REFUND_PENDING` if others remain pending.

#### P9. Who may cancel

**Resolution:** Merchant (or API key) may cancel `CREATED` or `AUTHORIZED`. `PENDING` is not cancellable (in-flight). Expired authorization job cancels `AUTHORIZED` past `authorization_expires_at`.

### Refunds

#### R1. Cap under lock

**Resolution:** `SELECT payment FOR UPDATE`, then `SUM(amount) WHERE status IN ('PENDING','COMPLETED')` + new amount `<= captured_amount`. Reject with 422 `REFUND_EXCEEDS_CAPTURED`.

#### R2. Provider refund call

Spec does not say whether refunds hit the mock provider.

**Resolution:** Yes. Refund attempt uses a provider idempotency key. PENDING = accepted locally + provider refund started. COMPLETED/FAILED from provider result or recon.

### Idempotency

#### I1. What is `operation`?

**Resolution:** Canonical `METHOD + " " + path` without query string, e.g. `POST /api/v1/payments`. Path parameters are part of the path (`POST /api/v1/payments/{id}/capture`).

#### I2. Request hash

**Resolution:** SHA-256 of UTF-8 `path + "\n" + canonical JSON` (object keys sorted recursively, no insignificant whitespace). Empty body hashes as empty string after the newline.

#### I3. Expiry vs uniqueness

**Resolution:** `expires_at` (24h) governs **response replay**. The unique constraint `(merchant_id, operation, key)` is **permanent**. After expiry, a replay of the same key still returns the stored response if the hash matches; it never starts a second payment. A **new** key cannot duplicate a payment because of business uniques (`orders` payment uniqueness where applicable, provider references, posting unique).

#### I4. In-progress wait

**Resolution:** Poll every 100ms up to 5s. If still `IN_PROGRESS`: 409 `IDEMPOTENCY_IN_PROGRESS`, `Retry-After: 2`, `retryable=true`. Hash mismatch: 409 `IDEMPOTENCY_KEY_REUSE`, not retryable.

#### I5. Resume vs re-execute

**Resolution:** Reconciliation inspects in-progress rows older than a threshold (e.g. 60s), queries the provider with the stored provider key, then completes tx2. It must not fire a new provider call unless the provider status API says the original call never arrived **and** the protocol for that operation allows a retry with the same provider key (provider is idempotent). Document the chosen path in TESTING.md when implemented.

#### I6. Rate limits in the storm test

**Resolution:** Spring profile `idempotency-storm` disables HTTP rate limits. No other production behaviour changes.

### Events and webhooks

#### E1. Sequence vs Kafka offsets

**Resolution:** `outbox_events.sequence` is monotonic **per payment_id**. Publisher uses `SELECT … FOR UPDATE SKIP LOCKED` but must not publish event n+1 for a payment before n is marked published (per-payment publish lock or “peek min unpublished sequence”).

#### E2. WebhookDeliveryRequested

**Resolution:** Event consumer for webhooks inserts delivery work; it does not HTTP-call merchants on the Kafka thread. Delivery worker sends HTTP.

#### E3. Local webhook receiver vs SSRF

**Resolution:** Default deny loopback/private/metadata after DNS and on every redirect. Profile `dev` may set `ledgerflow.webhooks.allow-loopback=true` for the Compose test receiver only.

### Auth and tenancy

#### S1. CUSTOMER role vs developer dashboard

The dashboard is merchant-centric; CUSTOMER is still a first-class role.

**Resolution:** Customers authenticate and may `GET` only their payments and refunds. They cannot create API keys, webhooks, or other merchants’ data. Registration of a customer is a merchant API (`POST /customers`), not public self-serve in v1. Public registration creates a **MERCHANT** user and merchant tenant.

#### S2. SUPPORT secrets

**Resolution:** API key plaintext never stored. Webhook secret encrypted; SUPPORT endpoints omit `secret` and redact `secret_hint`. Password hashes never in API responses. All SUPPORT reads write `audit_logs`.

#### S3. Password algorithm

**Resolution:** Argon2id via Spring Security (`Argon2PasswordEncoder`). Not BCrypt, unless Argon2 is unavailable in the Boot 4.2 crypto stack — then document the fallback.

### Frontend and ops

#### F1. “Generate test transactions”

**Resolution:** Dashboard calls the real `POST /api/v1/payments` (and related) with the logged-in merchant’s session. No SQL seed of captured payments for that button.

#### F2. Grafana / Prometheus

Not built in phase 0. Phase 9 provisions dashboards. No fake screenshots.

#### F3. Merchant payouts

Out of scope forever for this spec. No payout tables.

### Flaws that remain as product risk (not silently “fixed”)

1. **State machine cannot express SETTLED after a refund has started** — mitigated by `settled_at` (A4). Interviewers may still ask; answer with A4.
2. **Income account FEE_REVENUE** is not a balance-sheet account; trial balance including income will not be zero over a closed loop of capture+refund. Invariants are **per-journal balance** and **account.balance_minor = sum(entries)**. Do not assert global assets = liabilities + income without including FEE_REVENUE.
3. **No partial capture** — product limitation.
4. **Single mock provider** — no routing table.
5. **INR only** — schema is ready; application rejects other currencies.

---

## Phase notes

Subsequent phases append dated entries here: what shipped, commands run, failures, and leftover work. Do not delete this phase-0 section.

---

## Phases 1–11 Implementation — 2026-12-23

### Delivered

- **Phase 1 (Skeleton & Infra):** `backend/` (Spring Boot 4.2.1, Spring Modulith 2.2.0, Flyway 12.11.0, springdoc 3.3.0), `frontend/` (Next.js 16.5.3), `docker-compose.yml`, `deploy/backend/Dockerfile`, `deploy/frontend/Dockerfile`, `deploy/postgres/init-roles.sql`, `Makefile`, `.github/workflows/ci.yml`, `.env.example`.
- **Phase 2 (Auth & Tenancy):** Flyway `V1` (`merchants`, `customers`, `users`, `refresh_tokens`, `api_keys`, `audit_logs`), Argon2id passwords, HMAC-SHA256 JWT httpOnly cookies + rotating refresh tokens (reuse revokes family), double-submit CSRF, Redis rate limiter (fail-closed on login/register, disabled in `idempotency-storm`), tenant isolation, and audited `SUPPORT` reads.
- **Phase 3 (Ledger):** Flyway `V2` (`ledger_accounts`, `ledger_journals`, `ledger_entries`, deferred `check_balanced_journal()` constraint trigger, `reject_immutable_mutation()` triggers, platform INR accounts), `LedgerPostingService` (ordered `FOR UPDATE` locks, signed `balance_minor`), `LedgerReconciliationService`.
- **Phase 4 (Payments & Idempotency):** Flyway `V3`, `PaymentStatus` state machine, `MockProviderClient` (all 7 modes + `queryStatus`), two-phase `IdempotencyService`, `PaymentService` (automatic & manual capture, cancel, `UNKNOWN` handling, authorization expiry).
- **Phase 5 (Refunds & Settlement):** Flyway `V4`, `RefundService` (payment lock + cap check, `REFUND_ACCEPTED`, `REFUND_COMPLETED_UNSETTLED`, `REFUND_COMPLETED_SETTLED`, `REFUND_ACCEPTED_REVERSAL`), `SettlementService` (batch settlement, `settled_at` independent of refund status).
- **Phase 6 (Events):** Flyway `V5` (`outbox_events`, `processed_events`), `OutboxService`, `OutboxPublisher` (`FOR UPDATE SKIP LOCKED` preserving per-payment `sequence`), `ProcessedEventService`.
- **Phase 7 (Webhooks):** Flyway `V5` (`webhook_endpoints`, `webhook_deliveries`), `SsrfGuard` (DNS resolution + private/loopback/metadata block + redirect re-validation), `WebhookCryptoService` (AES-GCM + HMAC-SHA256), `WebhookService`, `WebhookKafkaConsumer`, `WebhookDeliveryWorker`.
- **Phase 8 (Frontend):** Next.js 16.5.3 dark-first dashboard with `/`, `/login`, `/register`, `/overview` (with real-API "Generate test transactions"), `/payments`, `/payments/[id]`, `/ledger`, `/refunds`, `/developers`, `/reliability`, `/admin`, plus Playwright config & E2E spec.
- **Phases 9–11 (Observability, Failures, Docs):** Prometheus & Grafana provisioning (`deploy/grafana/dashboards/ledgerflow-overview.json`), `FailureInjectionService`, `k6/payments-smoke.js`, `TESTING.md`, `FAILURE_ANALYSIS.md`, `PERFORMANCE_REPORT.md`, `README.md`.

### Verification & Gaps

- `mvn -f ledgerflow/backend/pom.xml test -Dgroups="!integration"`: **Passed (9/9)** — `ModulithArchitectureTest` (3/3), `PaymentStateMachineTest` (3/3), `WebhookCryptoAndSsrfTest` (2/2), `LedgerPropertyTest` (1/1, 1000 jqwik tries).
- **Blocked by environment:** Docker Desktop daemon (`//./pipe/dockerDesktopLinuxEngine`) was not running, so `LedgerflowIntegrationTest` (Testcontainers Postgres + Kafka), `docker compose up`, live Playwright E2E, and `k6` benchmarks could not be executed in this session.
