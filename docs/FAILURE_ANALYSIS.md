# Failure Analysis

Failure injection endpoints are gated behind `ledgerflow.failures.enabled=true` (`dev` / `demo` profiles) and require `ADMIN` role (`/api/v1/admin/failures/{scenario}`).

## Scenarios

| Scenario | Injection mechanism | Expected & designed recovery | Integrity check |
| --- | --- | --- | --- |
| Provider timeout | `POST /admin/failures/provider_timeout` (`enabled: true`) | Attempt recorded as `UNKNOWN`; payment stays `PENDING`/`AUTHORIZED`; conflicting mutations return `409 PAYMENT_ATTEMPT_UNKNOWN`; `ReconciliationWorker` queries `MockProviderClient.queryStatus` and completes or fails | `GET /ledger/reconciliation` reports 0 mismatches |
| Provider unavailable | `POST /admin/failures/provider_unavailable` (`enabled: true`) | Attempt recorded as `FAILED`; payment transitions to `FAILED`; zero ledger journals posted | `GET /ledger/reconciliation` reports 0 mismatches |
| Outbox / Kafka interruption | Stop `kafka` container in Compose | Outbox rows remain `PENDING` in Postgres; `OutboxPublisher` retries with `FOR UPDATE SKIP LOCKED` preserving per-payment `sequence` | Zero lost events after broker restart |
| Worker killed | `docker compose kill backend-worker` | In-flight Kafka offsets are not committed; `processed_events` deduplicates redelivered events on restart | Zero duplicate webhook deliveries or notifications |
| Webhook receiver down | Target returns 5xx / connection refused | `WebhookDeliveryWorker` schedules exponential backoff up to 5 attempts, then moves to `DEAD_LETTER`; manual retry preserves `event_id` | `uq_webhook_delivery_succeeded` prevents duplicate success |
| Redis down | Stop `redis` container | `POST /auth/login` and `/auth/register` fail closed (`503 DEPENDENCY_UNAVAILABLE`); financial POSTs fail open | Rate-limit behavior matches `SECURITY.md` |

> **Note:** Live fault-injection execution against Docker Compose was not run in this environment because the Docker Desktop daemon was not running.
