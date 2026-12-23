# Testing

## Running tests

- **Unit, architecture, property-based, and frontend typecheck** (no Docker required):
  ```bash
  make verify
  ```
  Or directly:
  ```bash
  cd backend && mvn test -Dgroups="!integration"
  cd frontend && npm run typecheck
  ```

- **Integration tests** (requires Docker running for Testcontainers PostgreSQL 18.7 + Kafka 4.4.0):
  ```bash
  cd backend && mvn test -Dgroups="integration"
  ```

- **Playwright E2E tests** (requires Compose stack running):
  ```bash
  cd frontend && RUN_LIVE_E2E=1 npx playwright test
  ```

## Test suites

| Suite | Scope | Verified in session |
| --- | --- | --- |
| `ModulithArchitectureTest` | Spring Modulith boundaries + ArchUnit controller & ledger isolation | Passed (3/3) |
| `PaymentStateMachineTest` | State machine transitions, HALF_UP fee rounding, signed balance deltas | Passed (3/3) |
| `WebhookCryptoAndSsrfTest` | AES-GCM secret encryption, HMAC-SHA256 verification, 5m skew, SSRF blocks | Passed (2/2) |
| `LedgerPropertyTest` | jqwik 1,000-try property test for double-entry & negative `MERCHANT_PAYABLE` | Passed (1/1, 1000 tries) |
| `LedgerflowIntegrationTest` | Testcontainers Postgres triggers, 100-req idempotency storm, full refund negative payable | Compiled; requires Docker daemon |
