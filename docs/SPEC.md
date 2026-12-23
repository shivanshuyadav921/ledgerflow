# LedgerFlow specification

Frozen 2026-12-23 from the phase-0 product brief. Implementation follows this document plus locked resolutions in [DEVELOPMENT_LOG.md](DEVELOPMENT_LOG.md). Do not weaken invariants to make a test pass.

Distributed payment processing and transaction infrastructure (simulated). Quality bar: internship portfolio that survives a serious engineering interview.

## 1. Product

Merchants, customers, orders; authorize, capture, decline, cancel, settle, refund; double-entry ledger; asynchronous events; webhooks; retries; duplicate prevention; monitoring; failure simulation.

## 2. Stack

- Backend: Java 21, Spring Boot 4.x (latest stable, 4.1 or newer), Spring Security, Data JPA/Hibernate, Maven, Bean Validation, REST, Flyway, OpenAPI.
- Frontend: Next.js 16, React, TypeScript, Tailwind, shadcn/ui, Recharts.
- Infra: PostgreSQL, Redis, Kafka (KRaft mode), Docker Compose, Toxiproxy.
- Tests: JUnit 5, Mockito, Testcontainers, REST Assured, ArchUnit, Playwright (smoke), k6.
- Observability: Prometheus, Grafana, OpenTelemetry, JSON logs.

Pin exact versions and image tags; check support status and compatibility in phase 0. See [VERSIONS.md](VERSIONS.md).

## 3. Architecture

Modular monolith plus worker processes (outbox publisher, event consumers, webhook delivery, reconciliation) built from the same codebase. No microservices.

Modules: api, auth, merchant, customer, order, payment, ledger, refund, events, webhook, notification, admin/observability.

## 4. Accounting

Accounts: CUSTOMER_CLEARING (per customer), MERCHANT_PAYABLE (per merchant, liability), PAYMENT_CLEARING (receivable from provider, asset), PLATFORM_CASH (asset), REFUND_PAYABLE (liability), FEE_REVENUE (income). One currency (INR) at first; schema carries currency.

| Event | Debit | Credit |
|---|---|---|
| Authorization | none: recorded as a hold on the payment | none |
| Capture | CUSTOMER_CLEARING | MERCHANT_PAYABLE |
| Capture, provider receivable | PAYMENT_CLEARING | CUSTOMER_CLEARING |
| Fee | MERCHANT_PAYABLE | FEE_REVENUE |
| Settlement | PLATFORM_CASH | PAYMENT_CLEARING |
| Refund accepted | MERCHANT_PAYABLE | REFUND_PAYABLE |
| Refund completed, unsettled payment | REFUND_PAYABLE | PAYMENT_CLEARING |
| Refund completed, settled payment | REFUND_PAYABLE | PLATFORM_CASH |
| Refund failed | reversal of "Refund accepted" | |

- Fees: configurable basis points, integer rounding half-up, not returned on refund. MERCHANT_PAYABLE may therefore go negative; show it honestly.
- Merchant payouts are out of scope.
- A batch settlement job settles captured payments, net of completed refunds.
- Database enforcement: deferred constraint trigger for balanced journals; triggers and revoked privileges block UPDATE/DELETE; the app's DB role differs from the migration role; unique (source_type, source_id, journal_type) prevents double posting.
- Balances are maintained in the posting transaction, locking accounts in a fixed order. A reconciliation job compares them with entry sums and alerts on any difference.

## 5. Payment state machine

| From | Allowed to |
|---|---|
| CREATED | PENDING, CANCELLED |
| PENDING | AUTHORIZED, DECLINED, FAILED |
| AUTHORIZED | CAPTURED, CANCELLED |
| CAPTURED | SETTLED, REFUND_PENDING |
| SETTLED | REFUND_PENDING |
| REFUND_PENDING | PARTIALLY_REFUNDED, REFUNDED, previous state on failure |
| PARTIALLY_REFUNDED | REFUND_PENDING |

- DECLINED = provider said no. FAILED = confirmed not processed. Expired authorization = CANCELLED with a reason.
- Settlement is also stored as `settled_at`, independent of refund status.
- Attempts have their own status: STARTED, SUCCEEDED, DECLINED, FAILED, UNKNOWN. A timeout gives UNKNOWN: the payment keeps its state, conflicting operations are rejected, and reconciliation queries the provider by its reference.
- Each provider call carries a provider-side idempotency key.
- Every transition writes history. Use optimistic or row locking.
- Capture is full amount only.
- Mock provider modes: success, decline, timeout (both processed and not processed underneath), temporary network error, delayed response, unavailable. Include a status query API.

## 6. Refunds

Full and partial, several per payment. Refund states: PENDING, COMPLETED, FAILED. Pending plus completed must never exceed captured, checked under a lock on the payment. Only one payment-level REFUND_PENDING status even with several pending refunds.

## 7. Idempotency

- Required on every financial mutation, header `Idempotency-Key`.
- Unique (merchant_id, operation, key). Store request hash (canonical body plus path), status, resource ID, response code and body, expiry (24h).
- Flow: tx1 claims the key and records intent; provider call; tx2 applies the result and stores the response.
- Same key, same request: original response. Different request: 409. Still in progress: wait up to 5s, then 409 with a retryable code and Retry-After.
- A crashed in-progress record is resumed by reconciliation, never blindly re-executed.
- Expiry must not allow a second financial effect: keep database uniqueness on business references too.
- Critical test: 100 simultaneous identical `POST /payments` with automatic capture and one key gives exactly one payment, one capture and one set of capture journals; every caller gets the original outcome, after retrying if told to. Disable rate limiting only in this test's profile.

## 8. Events

Events: PaymentCreated, PaymentAuthorized, PaymentCaptured, PaymentDeclined, PaymentSettled, RefundCreated, RefundCompleted, WebhookDeliveryRequested.

- Transactional outbox; publisher retries safely with several instances without reordering events of one payment.
- Partition key = payment ID; events carry event ID, sequence, schema version and correlation ID.
- At-least-once delivery. Consumers dedupe by (consumer, event_id) in the same transaction as their effect.
- Exponential backoff with jitter, dead-letter topics, safe replay, processing state.
- Never claim end-to-end exactly-once.

## 9. Webhooks

Registration, generated secret shown once and encrypted at rest, HMAC-SHA256 over `timestamp.rawBody`, 5-minute tolerance, event ID for replay protection, retry schedule, delivery logs with response codes, manual retry, dead-letter state, event history, local test receiver.

SSRF protection: HTTPS only, block private, loopback and metadata addresses after DNS resolution and on redirects. The local receiver is allowed only by an explicit dev-profile allowlist.

## 10. Security

- Dashboard: short-lived JWT in httpOnly secure cookies, rotating refresh tokens, CSRF protection.
- Merchant server API: API keys, hashed, shown once, revocable.
- Argon2id or BCrypt passwords; CORS; rate limits (fail closed for login, open elsewhere if Redis is down); request size limits; audit log; env-based secrets.
- Roles: ADMIN (platform management), MERCHANT (own tenant only), CUSTOMER (read own payments and refunds only), SUPPORT (read-only, audited, no secrets). Write the permission matrix in SECURITY.md and test it.
- Tenant tests for every resource: payments, customers, orders, refunds, API keys, webhooks, ledger views.

## 11. Frontend

Premium dark-first fintech developer dashboard with its own identity, not a generic template. Good typography, clear hierarchy, subtle motion, accessible, responsive.

- Public landing: overview, features, architecture, docs link, sign-in/registration.
- Auth: login, registration, protected routes, session handling.
- Overview: volume, successful, failed, refunds, success rate, recent transactions, volume charts.
- Payments: table, search, filters, detail, state history, provider response.
- Ledger: accounts, journals, debits/credits, reconciliation, reversals.
- Refunds: requests, partial refunds, history, state.
- Developers: API keys, webhooks, delivery logs, API docs, request logs.
- Reliability: health, consumer lag, failed jobs, retries, dead letters, latency, error rate.
- Admin: merchants, users, provider settings, failure injection, audit logs.

Empty states offer "generate test transactions", which goes through the real APIs.

## 12. Observability

Metrics: request count, latency p50/p95/p99, error rate, success rate, provider timeouts, consumer lag, outbox backlog, webhook success, retries, dead letters, unresolved UNKNOWN attempts, reconciliation mismatches. No merchant or payment IDs as metric labels. Provisioned Grafana dashboards, traces across HTTP, outbox, Kafka and webhooks.

## 13. Failure simulation (admin only, disabled outside dev/demo)

Provider timeout, provider unavailable, Kafka interruption, worker killed, webhook receiver down, database interruption, Redis down, duplicate delivery, delayed delivery.

For each, in FAILURE_ANALYSIS.md: initial conditions, injection, symptoms, recovery, integrity check, final state.

## 14. Testing

- Unit: state transitions, ledger balancing, refunds, idempotency, access control.
- Integration (real Postgres and Kafka): payment, capture, refund, posting, events, outbox, webhook retries.
- Concurrency: the 100-request test; concurrent captures, partial refunds, balance updates.
- Failure: provider timeout, worker restart, duplicate event, Kafka and database interruption.
- Security: unauthorized, cross-tenant, bad JWT, replayed webhook, bad signature, SSRF.
- Property-based test: random operation sequences never break ledger invariants.
- CI on GitHub Actions runs `make verify`.

## 15. Performance

k6: create, authorize, capture, list, duplicate storm, webhook delivery. Report RPS, p50/p95/p99, errors, resource use, hardware, config, dataset, workload, duration. Real measured numbers only. Optimize after measuring.

## 16. Data

Tables: users, refresh_tokens, merchants, customers, api_keys, orders, payments, payment_attempts, payment_state_history, ledger_accounts, ledger_journals, ledger_entries, settlements, refunds, idempotency_records, outbox_events, processed_events, webhook_endpoints, webhook_deliveries, audit_logs.

UUIDs, foreign keys, unique and check constraints, indexes, explicit transaction boundaries. ER diagram in Mermaid.

## 17. Deliverables

Dockerfiles, Compose with health checks (backend, workers, frontend, Postgres, Redis, Kafka, Prometheus, Grafana), `.env.example`, one-command startup, seeded demo data.

Docs: README, ARCHITECTURE, DATABASE_DESIGN, API_DOCUMENTATION, SECURITY, TESTING, PERFORMANCE_REPORT, FAILURE_ANALYSIS, DEVELOPMENT_LOG, TODO.

## 18. Definition of done

Each item needs a test or documented command as evidence: authentication; tenant isolation; payment create and capture; refunds; balanced ledger; idempotency; no concurrent duplicates; Kafka processing; outbox; webhook signatures; retry and dead letters; failure simulations; dashboards; frontend on real APIs; all tests pass; Compose starts everything; API docs; no known critical security issues; clean clone runs from README.

No TODOs in financial paths, no suppressed exceptions, no broken navigation, no unverified deployment claims. If something cannot be completed, state why and what remains.
