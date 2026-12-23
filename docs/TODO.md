# TODO — phased work and gates

Do not start phase N+1 until phase N’s gate passes **when you run it**. Evidence goes in [DEVELOPMENT_LOG.md](DEVELOPMENT_LOG.md). Spec: [SPEC.md](SPEC.md).

---

## Phase 0 — Design (this phase)

**Status:** complete 2026-12-23.

Delivered: repository assessment, [VERSIONS.md](VERSIONS.md), [ARCHITECTURE.md](ARCHITECTURE.md), [DATABASE_DESIGN.md](DATABASE_DESIGN.md), [API_DOCUMENTATION.md](API_DOCUMENTATION.md), [SECURITY.md](SECURITY.md), this file, [DEVELOPMENT_LOG.md](DEVELOPMENT_LOG.md) (ambiguities), [AGENTS.md](../AGENTS.md), frozen [SPEC.md](SPEC.md), pointer [README.md](../README.md).

**Gate:** design docs exist; no application code. **Passed** by file presence (no `make verify` yet).

---

## Phase 1 — Skeleton

**Goal:** Repo layout, backend and frontend skeletons, Compose for Postgres/Redis/Kafka, Flyway baseline, Makefile, CI, health checks.

**Tasks:**

- [ ] `backend/` Spring Boot 4.2.1, Java 21, `spring-boot-starter-webmvc`, actuator health, Modulith empty modules (`package-info`).
- [ ] Flyway baseline + DB init roles (`ledgerflow_migrate`, `ledgerflow_app`) even if only `schema_migrations`.
- [ ] `frontend/` Next.js 16.5.3 app that builds; placeholder page.
- [ ] Compose: Postgres 18.7, Redis 8.12.2, Kafka 4.4.0, backend, frontend; healthchecks.
- [ ] Dockerfiles pinned per VERSIONS.md.
- [ ] `Makefile`: `up`, `down`, `verify` (compile + unit tests + frontend typecheck at minimum).
- [ ] GitHub Actions: `make verify`.
- [ ] `.env.example`.
- [ ] Record exact frontend generator versions in VERSIONS.md / DEVELOPMENT_LOG.

**Gate:** clean `make up` and `make verify` pass on the implementer’s machine. Log commands and exit codes.

---

## Phase 2 — Auth and tenancy

**Goal:** Users, roles, sessions, merchants, customers, API keys, audit log per SPEC §10.

**Tasks:**

- [ ] Schema: users, refresh_tokens, merchants, customers, api_keys, audit_logs.
- [ ] Argon2id, JWT cookies, rotating refresh, CSRF, CORS, rate limits (login fail closed).
- [ ] Permission matrix from SECURITY.md as Spring Security rules.
- [ ] Tests: each matrix cell that is “—” returns 401/403; cross-tenant 404/403 for listed resources that exist in this phase (customers, api keys; payments later).
- [ ] SUPPORT redaction and audit on reads.

**Gate:** permission matrix and cross-tenant tests pass.

---

## Phase 3 — Ledger

**Goal:** SPEC §4 only. No payment HTTP API.

**Tasks:**

- [ ] Invariant tests **first** (unbalanced journal, update, delete, duplicate source, concurrent posting, jqwik sequences).
- [ ] Flyway: accounts, journals, entries, deferred balance trigger, immutability triggers, grants.
- [ ] `LedgerPostingService` with ordered locks and cached balances.
- [ ] Reconciliation job (can be a service method + scheduled stub).
- [ ] Account seeding for platform accounts.

**Gate:** unbalanced, updated, deleted, and duplicate postings are rejected **by the database**; concurrent posting and property tests pass.

---

## Phase 4 — Payments and idempotency

**Goal:** Orders, SPEC §5 and §7, mock provider, UNKNOWN reconciliation.

**Tasks:**

- [ ] Schema: orders, payments, attempts, history, idempotency_records.
- [ ] State machine + history + optimistic/row locking.
- [ ] Mock provider modes including both timeout flavours + status query.
- [ ] Two-phase idempotency; storm profile `idempotency-storm`.
- [ ] Authorization expiry worker.
- [ ] Tests: transitions, timeout → UNKNOWN and frozen payment, 100 concurrent POST /payments automatic capture.

**Gate:** 100-request test passes **20 runs in a row**; timeout tests end in the correct state.

---

## Phase 5 — Refunds and settlement

**Goal:** SPEC §6 and settlement; journals match SPEC §4 table.

**Tasks:**

- [ ] Refunds with lock + cap; payment REFUND_PENDING semantics.
- [ ] Journals: refund accepted / completed unsettled / completed settled / reversal.
- [ ] Batch settlement job; `settled_at` vs status (DEVELOPMENT_LOG A4–A6).
- [ ] Concurrent partial refund tests.
- [ ] Negative MERCHANT_PAYABLE test (fee kept).

**Gate:** concurrent partial refunds never exceed captured; journals match the SPEC §4 table.

---

## Phase 6 — Events

**Goal:** SPEC §8.

**Tasks:**

- [ ] Outbox in the same transaction as payment/refund writes.
- [ ] Publisher with multi-instance safety and per-payment order.
- [ ] Kafka topics + DLQ + consumers + `processed_events`.
- [ ] Tests: broker outage, publisher restart, duplicate delivery.

**Gate:** broker outage, publisher restart, and duplicate delivery lose nothing and apply each effect once.

---

## Phase 7 — Webhooks

**Goal:** SPEC §9.

**Tasks:**

- [ ] Registration, secret once, encryption at rest, HMAC, replay, retries, DLQ, manual retry, delivery logs.
- [ ] SSRF protections; local receiver on dev allowlist.
- [ ] Consumer: WebhookDeliveryRequested → deliveries.

**Gate:** signature, replay, retry, dead-letter, and SSRF tests pass.

---

## Phase 8 — Frontend

**Goal:** SPEC §11 against real endpoints.

**Tasks:**

- [ ] **Propose visual direction and wait for approval** before implementing screens.
- [ ] Landing, auth, overview, payments, ledger, refunds, developers, reliability, admin.
- [ ] Empty state “generate test transactions” via real APIs.
- [ ] Playwright: login, create payment, refund, view ledger; **360px and desktop**.

**Gate:** Playwright covers those flows at 360px and desktop.

---

## Phase 9 — Observability

**Goal:** SPEC §12.

**Tasks:**

- [ ] Metrics listed in spec; no merchant/payment id labels.
- [ ] OTel traces HTTP → outbox → Kafka → webhooks.
- [ ] Prometheus + Grafana in Compose; provisioned dashboards.
- [ ] JSON logs.

**Gate:** dashboards show live data from a generated workload (screenshot or Grafana query evidence in DEVELOPMENT_LOG).

---

## Phase 10 — Failures

**Goal:** SPEC §13.

**Tasks:**

- [ ] Admin failure injection (disabled outside dev/demo).
- [ ] Scripts for each scenario.
- [ ] [FAILURE_ANALYSIS.md](FAILURE_ANALYSIS.md): initial conditions, injection, **observed** symptoms, recovery, integrity check, final state.

**Gate:** every scenario is scripted, run, and documented with observed results.

---

## Phase 11 — Performance and release

**Goal:** SPEC §15 then audit SPEC §18.

**Tasks:**

- [ ] k6: create, authorize, capture, list, duplicate storm, webhook delivery.
- [ ] [PERFORMANCE_REPORT.md](PERFORMANCE_REPORT.md) with **measured** numbers only (hardware, config, dataset, duration).
- [ ] [TESTING.md](TESTING.md).
- [ ] SPEC §18 evidence table in DEVELOPMENT_LOG or TESTING.md.
- [ ] README one-command startup; seeded demo data.
- [ ] Hostile self-audit: no TODOs in financial paths, no swallowed exceptions, no broken nav, no unverified claims.

**Gate:** a fresh clone runs from the README. `make verify` green.

---

## SPEC §18 evidence (fill in phase 11)

| Item | Evidence (test or command) | Status |
| --- | --- | --- |
| Authentication | | open |
| Tenant isolation | | open |
| Payment create and capture | | open |
| Refunds | | open |
| Balanced ledger | | open |
| Idempotency | | open |
| No concurrent duplicates | | open |
| Kafka processing | | open |
| Outbox | | open |
| Webhook signatures | | open |
| Retry and dead letters | | open |
| Failure simulations | | open |
| Dashboards | | open |
| Frontend on real APIs | | open |
| All tests pass | | open |
| Compose starts everything | | open |
| API docs | | open |
| No known critical security issues | | open |
| Clean clone from README | | open |

---

## After each phase

New chat: hostile senior review, **do not edit**. Rank findings with file and line. Races, partial commits, double posting, tenant leaks, tests that pass if the code is broken, claims without evidence.
