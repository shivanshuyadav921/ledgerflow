# LedgerFlow — Master Repository Audit Report

**Audit Date:** 2026-12-23  
**Auditor:** Principal Engineer / Distributed Systems / Security / SRE Audit  
**Repository:** `c:\Users\shiva\OneDrive\Desktop\ledgerFlow\ledgerflow`

---

## 1. Executive Summary

LedgerFlow is a simulated payment processor and double-entry ledger built as a Spring Boot `4.2.1` + Spring Modulith `2.2.0` modular monolith with a Next.js `16.5.3` App Router dashboard, Flyway PostgreSQL `18.7` migrations, Kafka `4.4.0` (KRaft) transactional outbox, Redis `8.12.2` rate limiting, and Prometheus/Grafana observability.

During this audit, **1 P0 tenant-isolation defect** (`LedgerController` unfiltered journal listing/detail leak across merchants), **3 P1 reliability/deployment defects** (`PaymentService` stuck `IN_PROGRESS` idempotency records on state/not-found errors, missing `PENDING` refund reconciliation in `RefundService`/`ReconciliationWorker`, and missing `curl` in `deploy/backend/Dockerfile` for Compose healthchecks), and **1 P2 build warning** (`next.config.ts` Turbopack root) were identified and **FIXED**.

All non-Docker verification suites (backend unit, Modulith/ArchUnit boundaries, jqwik 1,000-try property tests, JWT/idempotency regression tests, frontend TypeScript typecheck, and Next.js production build) **PASSED**. Live container-dependent checks (Testcontainers Postgres/Kafka integration tests, Docker Compose startup, live Playwright E2E, and `k6` load benchmarks) are **BLOCKED** in this environment because the Docker Desktop daemon (`//./pipe/dockerDesktopLinuxEngine`) was not running.

---

## 2. Repository Inventory

- **Root:** `AGENTS.md`, `README.md`, `Makefile`, `docker-compose.yml`, `.env.example`, `.gitignore`, `.github/workflows/ci.yml`
- **Backend (`backend/`):** `pom.xml`, `src/main/resources/application*.yml`, 6 Flyway migrations (`V1`–`V6`), 14 Modulith packages under `com.ledgerflow.*`, and 5 test suites under `src/test/java/com/ledgerflow/`.
- **Frontend (`frontend/`):** `package.json`, `tsconfig.json`, `next.config.ts`, `postcss.config.mjs`, `playwright.config.ts`, `src/lib/api.ts`, `src/components/AppShell.tsx`, 11 App Router pages, and `tests/e2e.spec.ts`.
- **Deployment & Benchmarks (`deploy/`, `k6/`):** Backend & frontend Dockerfiles, Postgres role init SQL, Prometheus config, Grafana provisioning + dashboard JSON, and `k6/payments-smoke.js`.
- **Docs (`docs/`):** `SPEC.md`, `VERSIONS.md`, `ARCHITECTURE.md`, `DATABASE_DESIGN.md`, `API_DOCUMENTATION.md`, `SECURITY.md`, `TESTING.md`, `FAILURE_ANALYSIS.md`, `PERFORMANCE_REPORT.md`, `TODO.md`, `DEVELOPMENT_LOG.md`.

---

## 3. Architecture Assessment — **VERIFIED**

- Modular monolith from one codebase and one JAR (`LedgerflowApplication`), with `api` and `worker` runtime modes.
- Spring Modulith boundaries and ArchUnit rules verified (`ModulithArchitectureTest`: 3/3 passed). `ledger` has zero dependencies on `payment` or `refund`; `@RestController` classes exist only in `com.ledgerflow.api`.

## 4. Frontend Assessment — **VERIFIED (Static/Build) / BLOCKED (Live Browser)**

- `npm run typecheck` (`tsc --noEmit`) and `npm run build` (`next build`) pass cleanly across all 12 routes (`/`, `/_not-found`, `/admin`, `/developers`, `/ledger`, `/login`, `/overview`, `/payments`, `/payments/[id]`, `/refunds`, `/register`, `/reliability`).
- Fixed `turbopack.root` in `frontend/next.config.ts`.
- Live browser/Playwright E2E against running backend is **BLOCKED** (Docker Desktop not running).

## 5. Backend & 6. API Verification — **FIXED & VERIFIED (Unit/Compile) / BLOCKED (Live HTTP)**

- All 10 REST controllers under `/api/v1/*` compile and map cleanly to backend services.
- **Fixed P0:** `LedgerController.listJournals` and `getJournal` previously allowed `MERCHANT` callers to query unfiltered journals across tenants. Now scoped via `LedgerPostingService.listJournalsForMerchant` and `getJournalForMerchant` (returning `404` on cross-tenant journal IDs).
- **Fixed P1:** `PaymentService.capturePayment` and `cancelPayment` now mark `idempotency_records` as `FAILED` on `LedgerflowException` instead of leaving them stuck in `IN_PROGRESS`.

## 7. Financial Correctness Assessment — **VERIFIED (Unit/Property) / BLOCKED (DB Trigger Integration)**

- Integer minor units (`long` paise) used throughout; `Money.feeBps` uses `RoundingMode.HALF_UP`.
- `PaymentStateMachineTest` (3/3) and `LedgerPropertyTest` (1,000 jqwik tries) **VERIFIED** balanced double-entry arithmetic and signed negative `MERCHANT_PAYABLE` when fees are retained on full refund.
- **Fixed P1:** Added `RefundService.reconcilePendingRefunds()` and wired it into `ReconciliationWorker` so `PENDING` refunds from provider timeouts are resolved via `MockProviderClient.queryStatus`.
- Live PostgreSQL deferred constraint trigger and immutability trigger execution (`LedgerflowIntegrationTest`) is **BLOCKED** (Docker Desktop not running).

## 8. Idempotency & Concurrency — **VERIFIED (Hashing/Unit) / BLOCKED (100-Request DB Storm)**

- Canonical JSON SHA-256 request hashing verified by `JwtAndIdempotencyTest`.
- 100-request concurrent `POST /payments` storm test (`LedgerflowIntegrationTest`) is compiled but **BLOCKED** (Docker Desktop not running).

## 9. Kafka & Redis Assessment — **NOT TESTED (Live Broker/Redis)**

- `OutboxPublisher` (`FOR UPDATE SKIP LOCKED` per-payment sequence ordering), `ProcessedEventService` (`INSERT ... ON CONFLICT DO NOTHING`), and `RateLimitService` (fail-closed on login/register, fail-open elsewhere) are implemented and compiled. Live broker/Redis outage tests are **BLOCKED** (Docker Desktop not running).

## 10. Webhook Assessment — **VERIFIED (Crypto/HMAC/SSRF Unit) / BLOCKED (Live HTTP Delivery)**

- `WebhookCryptoAndSsrfTest` (2/2) **VERIFIED** AES-256-GCM encryption/decryption, HMAC-SHA256 signing/verification, 5-minute timestamp skew rejection, and SSRF blocking of `http://`, `169.254.169.254`, `10.0.0.1`, and `127.0.0.1` (outside dev loopback allowlist).

## 11. Security Findings — **FIXED (P0 IDOR) / VERIFIED (Unit)**

- **Fixed P0:** Cross-tenant ledger journal leak in `LedgerController`.
- `JwtAndIdempotencyTest` **VERIFIED** HMAC-SHA256 JWT signing, tamper rejection, and expiry rejection.
- Argon2id password hashing, SHA-256 API key hashing, double-submit CSRF filter, and `SUPPORT` audit logging implemented.

## 12. Database Assessment — **BLOCKED (Live Postgres)**

- Flyway migrations `V1`–`V6` define all foreign keys, check constraints, partial unique indexes, deferred balance trigger, immutability triggers, and `ledgerflow_app` least-privilege grants. Live migration execution is **BLOCKED** (Docker Desktop not running).

## 13. Testing Results

| Command | Outcome | Scope |
| --- | --- | --- |
| `mvn -f ledgerflow/backend/pom.xml test -Dgroups="!integration"` | **PASSED (12/12)** | `ModulithArchitectureTest` (3), `PaymentStateMachineTest` (3), `WebhookCryptoAndSsrfTest` (2), `LedgerPropertyTest` (1 / 1000 tries), `JwtAndIdempotencyTest` (3) |
| `cd ledgerflow\frontend; npm run typecheck; npm run build` | **PASSED (exit 0)** | TypeScript strict check + Next.js 16.5.3 production build (12 routes) |
| `mvn -f ledgerflow/backend/pom.xml test -Dgroups="integration"` | **BLOCKED** | Docker Desktop daemon not running |
| `cd ledgerflow\frontend; RUN_LIVE_E2E=1 npx playwright test` | **BLOCKED** | Compose stack not running |

## 14. Performance Measurements — **BLOCKED**

- `k6/payments-smoke.js` is present; live benchmarking is **BLOCKED** (Docker Desktop not running). No synthetic numbers reported.

## 15. Deployment & 16. CI/CD Assessment — **FIXED (Dockerfile) / VERIFIED (Static) / BLOCKED (Live Compose)**

- **Fixed P1:** Added `curl` installation to `deploy/backend/Dockerfile` so `docker-compose.yml` healthchecks work.
- `.github/workflows/ci.yml` runs `make verify` (backend `test-compile`, non-integration unit/architecture tests, frontend `typecheck`).

## 17. Defects Discovered & 18. Fixes Implemented

| ID | Severity | Location | Root Cause & Fix | Status |
| --- | --- | --- | --- | --- |
| D1 | **P0** | `LedgerController.java`, `LedgerPostingService.java`, `LedgerJournalRepository.java` | `MERCHANT` calling `GET /ledger/journals` without filters or `GET /ledger/journals/{id}` could see other tenants' journals. Scoped queries to `ledger_accounts.merchant_id`. | **FIXED** |
| D2 | **P1** | `PaymentService.java` | `capturePayment` and `cancelPayment` left `idempotency_records` in `IN_PROGRESS` on `LedgerflowException`. Added `try/catch` calling `idempotencyService.fail(...)`. | **FIXED** |
| D3 | **P1** | `RefundService.java`, `RefundRepository.java`, `ReconciliationWorker.java` | `PENDING` refunds from provider timeouts were never reconciled. Added `reconcilePendingRefunds()`. | **FIXED** |
| D4 | **P1** | `deploy/backend/Dockerfile` | `eclipse-temurin:21-jre-noble` lacks `curl` needed by `docker-compose.yml` healthcheck. Added `apt-get install curl`. | **FIXED** |
| D5 | **P2** | `frontend/next.config.ts` | Next.js Turbopack workspace root warning. Set `turbopack: { root: __dirname }`. | **FIXED** |

## 19. Outstanding Issues & Remaining-Work Checklist

All remaining items require starting **Docker Desktop**:
- [ ] Start Docker Desktop and run `docker compose up -d --build` (verify all healthchecks, Grafana, Prometheus, Postgres, Redis, Kafka).
- [ ] Run `cd backend && mvn test -Dgroups="integration"` (verify DB triggers, 100-request idempotency storm, negative `MERCHANT_PAYABLE`).
- [ ] Run `cd frontend && RUN_LIVE_E2E=1 npx playwright test` (verify 360px mobile & desktop E2E).
- [ ] Run `k6/payments-smoke.js` and record real measured metrics in `docs/PERFORMANCE_REPORT.md`.
- [ ] Execute failure injection scenarios and record observed symptoms in `docs/FAILURE_ANALYSIS.md`.
- [ ] Update `docs/TODO.md` SPEC §18 evidence table.

## 20. Final Production-Readiness Assessment

The codebase is **architecturally sound, free of known P0/P1 code defects, and verified at the unit, property, architecture, and frontend-build levels**. Final production/interview-demo readiness requires running the remaining **Docker-dependent** integration, E2E, failure-injection, and k6 verification steps once Docker Desktop is started.
