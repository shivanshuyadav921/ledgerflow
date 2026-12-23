# Architecture

Modular monolith. One Maven module, one JAR, several OS processes. No microservices.

Package layout, workers, and data flows below are binding for phases 1–11. Spec: [SPEC.md](SPEC.md). Accounting and state-machine holes: [DEVELOPMENT_LOG.md](DEVELOPMENT_LOG.md).

## Repository layout (from phase 1)

```text
ledgerflow/
  AGENTS.md
  README.md
  Makefile
  docker-compose.yml
  .env.example
  docs/
  backend/                 # Maven, Spring Boot 4.2.1
    pom.xml
    src/main/java/com/ledgerflow/
    src/main/resources/db/migration/
  frontend/                # Next.js 16 App Router
  deploy/                  # Dockerfiles, Prometheus, Grafana provisioning
  k6/
```

## Processes

Same artifact. Entry: `com.ledgerflow.LedgerflowApplication`.

| Process | Config | Responsibility |
| --- | --- | --- |
| api | `ledgerflow.runtime=api` | HTTP, OpenAPI, dashboard BFF, merchant API |
| worker | `ledgerflow.runtime=worker` plus `ledgerflow.workers` CSV | Background only; web server off or management port only |

Worker flags: `outbox`, `consumer`, `webhook`, `reconciliation`. Compose runs **one worker container with all four** so a single kill covers “worker killed”. Tests may start a subset.

```mermaid
flowchart LR
  subgraph clients [Clients]
    Dash[NextDashboard]
    MerchAPI[MerchantServers]
  end
  subgraph jar [SameJAR]
    API[apiProcess]
    WOut[outboxPublisher]
    WCon[eventConsumers]
    WHook[webhookDelivery]
    WRec[reconciliation]
  end
  PG[(PostgreSQL)]
  RD[(Redis)]
  KF[KafkaKRaft]
  Prov[MockProvider]
  Dash --> API
  MerchAPI --> API
  API --> PG
  API --> RD
  API --> Prov
  WOut --> PG
  WOut --> KF
  WCon --> KF
  WCon --> PG
  WHook --> PG
  WRec --> PG
  WRec --> Prov
```

## Module boundaries

Spring Modulith application modules = packages under `com.ledgerflow`. Shared kernel: `com.ledgerflow.shared` (money, ids, errors, clock). Named interfaces expose only API types (commands, queries, events). Other modules must not depend on `internal` packages. ArchUnit + `ApplicationModules.verify()` in CI.

| Module | Owns | May depend on |
| --- | --- | --- |
| `shared` | `Money`, `CurrencyCode`, problem types | JDK only |
| `auth` | users, roles, sessions, CSRF, JWT cookies, API keys, password hashing | `shared`, `merchant` (tenant binding) |
| `merchant` | merchant tenant, `fee_bps` | `shared` |
| `customer` | merchant-scoped customers | `shared`, `merchant` |
| `order` | orders | `shared`, `merchant`, `customer` |
| `ledger` | accounts, journals, entries, balance updates, recon of balances | `shared` |
| `payment` | payments, attempts, history, mock provider client, UNKNOWN recon | `shared`, `merchant`, `customer`, `order`, `ledger`, `events` |
| `refund` | refunds, refund journals via ledger | `shared`, `payment`, `ledger`, `events` |
| `events` | outbox writer API, publisher, Kafka consumers, `processed_events`, DLQ | `shared` |
| `webhook` | endpoints, HMAC, SSRF, deliveries | `shared`, `events`, `merchant` |
| `notification` | in-app / log notifications for dashboard | `shared`, `events` |
| `admin` | platform users, provider settings, failure injection, audit queries | `shared`, `auth`, `merchant` |
| `observability` | metrics, tracing config, health contributors | `shared` |
| `api` | REST adapters, OpenAPI, idempotency HTTP filter, exception mapping | all of the above (adapter only) |

**Forbidden:** `ledger` depending on `payment`; `events` depending on `payment` internals; HTTP controllers outside `api` (except actuator); modules calling other modules’ repositories.

```mermaid
flowchart TB
  apiMod[api]
  pay[payment]
  ref[refund]
  led[ledger]
  ev[events]
  wh[webhook]
  auth[auth]
  mer[merchant]
  cus[customer]
  ord[order]
  adm[admin]
  ntf[notification]
  obs[observability]
  apiMod --> pay
  apiMod --> ref
  apiMod --> led
  apiMod --> auth
  apiMod --> mer
  apiMod --> cus
  apiMod --> ord
  apiMod --> wh
  apiMod --> adm
  apiMod --> obs
  pay --> led
  pay --> ev
  pay --> ord
  pay --> cus
  pay --> mer
  ref --> pay
  ref --> led
  ref --> ev
  wh --> ev
  ntf --> ev
  auth --> mer
```

## Request paths

### Dashboard session

Browser → Next.js (RSC / route handlers as BFF) → Spring `/api/v1/*` with httpOnly JWT access cookie + CSRF header. Refresh cookie rotates on `/auth/refresh`.

### Merchant API

`Authorization: Bearer lf_live_...` (prefix shown; secret hashed at rest). Same URL space. Tenant = API key’s `merchant_id`.

### Financial mutation

1. Idempotency filter requires `Idempotency-Key`.
2. tx1: insert `idempotency_records` `IN_PROGRESS` (unique claim) and persist intent (`CREATED` payment, etc.).
3. Provider I/O **outside** the DB transaction (or after commit of tx1).
4. tx2: apply state machine + ledger + outbox; store HTTP response on the idempotency row.

Same key + same hash → replay stored response. Same key + different hash → 409. In progress → wait ≤5s then 409 retryable.

## Ledger posting

`LedgerPostingService` is the only writer:

1. Lock accounts by `id` ascending.
2. Insert `ledger_journals` then `ledger_entries`.
3. Update `ledger_accounts.balance_minor`.
4. Commit. Deferred trigger checks journal balance. Unique `(source_type, source_id, journal_type)` rejects duplicates.

Application role cannot UPDATE/DELETE journals or entries.

Journal types: `CAPTURE`, `CAPTURE_PROVIDER`, `FEE`, `SETTLEMENT`, `REFUND_ACCEPTED`, `REFUND_COMPLETED_UNSETTLED`, `REFUND_COMPLETED_SETTLED`, `REFUND_ACCEPTED_REVERSAL`.

## Events

Transactional outbox in the same commit as the business write.

| Field | Rule |
| --- | --- |
| `event_id` | UUID, also Kafka header |
| `sequence` | monotonic per `payment_id` |
| `schema_version` | integer, start at 1 |
| `correlation_id` | from incoming request or new UUID |
| Kafka key | `payment_id` |

Topics: `ledgerflow.events`, `ledgerflow.events.dlq`. Publisher is idempotent (publish then mark `PUBLISHED`). Multiple publisher instances allowed; per-payment order preserved (see DEVELOPMENT_LOG E1).

Consumers: `processed_events (consumer_name, event_id)` unique, inserted in the same transaction as the side effect. At-least-once only.

Event names: `PaymentCreated`, `PaymentAuthorized`, `PaymentCaptured`, `PaymentDeclined`, `PaymentSettled`, `RefundCreated`, `RefundCompleted`, `WebhookDeliveryRequested`.

## Reconciliation workers

- **UNKNOWN attempts:** query mock provider status by provider reference; complete the attempt; never double-post (ledger unique).
- **Stuck idempotency IN_PROGRESS:** resume from provider status (DEVELOPMENT_LOG I5).
- **Ledger:** `account.balance_minor` vs `sum(entries)`; metric + alert, no auto-rewrite of entries.
- **Authorization expiry:** `AUTHORIZED` and `authorization_expires_at < now` → `CANCELLED` reason `AUTHORIZATION_EXPIRED`.
- **Settlement batch:** captured (or refund-in-flight) payments with `settled_at IS NULL` and remaining clearing ≠ 0.

## Mock provider

In-process module used by `payment` / `refund`. Modes (admin + merchant test header `X-Ledgerflow-Provider-Mode` in dev/demo): `success`, `decline`, `timeout_processed`, `timeout_not_processed`, `temp_error`, `delayed`, `unavailable`. Status query API is internal (`ProviderClient.query(reference)`), not a public merchant route.

## Failure simulation

Admin APIs under `/api/v1/admin/failures/*`, enabled only when `ledgerflow.failures.enabled=true` (dev/demo). Toxiproxy for network partitions. Documented in phase 10 `FAILURE_ANALYSIS.md`.

## Observability

- JSON logs (no secrets, no PAN — we have none; still no API keys).
- Micrometer Prometheus scrape on the management port.
- OTel traces: HTTP → DB → outbox publish → Kafka consume → webhook HTTP.
- Metric names live in SPEC §12. Cardinality: outcome, method, route **template**, worker name — never merchant_id or payment_id.

## What phase 0 does not claim

This document is design. It is not evidence that Compose starts or that tests pass.
