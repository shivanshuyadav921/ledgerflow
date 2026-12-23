# API contract

Base path: `/api/v1`. OpenAPI is generated in later phases (`springdoc` UI at `/swagger-ui.html`, spec at `/v3/api-docs`). This file is the design contract.

Auth: dashboard session **or** merchant API key. CSRF applies to cookie-authenticated mutating requests.

## Conventions

- JSON, UTF-8, `application/json`.
- UUIDs as strings. Money as integer paise: `"amount_minor": 10000` with `"currency": "INR"` (100.00 INR).
- Pagination: `page` (0-based), `size` (default 20, max 100). Response: `{ items, page, size, total }`.
- Financial mutations require header `Idempotency-Key` (UUIDv4 recommended, 8–128 chars).
- Correlation: `X-Correlation-Id` accepted or generated; echoed on the response.
- Dev/demo only: `X-Ledgerflow-Provider-Mode` for mock behaviour.

### Error body

```json
{
  "code": "IDEMPOTENCY_KEY_REUSE",
  "message": "Idempotency-Key was reused with a different request",
  "retryable": false,
  "details": {}
}
```

| HTTP | Typical codes |
| --- | --- |
| 400 | `VALIDATION_ERROR` |
| 401 | `UNAUTHENTICATED` |
| 403 | `FORBIDDEN` |
| 404 | `NOT_FOUND` |
| 409 | `IDEMPOTENCY_KEY_REUSE`, `IDEMPOTENCY_IN_PROGRESS`, `PAYMENT_ATTEMPT_UNKNOWN`, `ILLEGAL_STATE_TRANSITION` |
| 422 | `REFUND_EXCEEDS_CAPTURED`, `CAPTURE_AMOUNT_MISMATCH` |
| 429 | `RATE_LIMITED` |
| 503 | `DEPENDENCY_UNAVAILABLE` |

`IDEMPOTENCY_IN_PROGRESS` includes `Retry-After: 2` and `retryable: true`.

### Idempotency

Applies to: create payment, capture, cancel, create refund, create webhook endpoint, create API key (non-financial but still keyed), admin failure inject (optional).

Replay after success returns the original status code and body. Hash mismatch → 409 `IDEMPOTENCY_KEY_REUSE`.

## Authentication

### `POST /auth/register`

Public. Creates merchant tenant + MERCHANT user.

Body: `{ "email", "password", "merchant_name" }`  
Response 201: `{ "user_id", "merchant_id", "email" }` plus Set-Cookie if auto-login; otherwise require login.

### `POST /auth/login`

Body: `{ "email", "password" }`  
Sets httpOnly `access_token`, `refresh_token`. CSRF cookie (`csrf_token`, readable). Rate-limited; **fail closed** if Redis is down.

### `POST /auth/refresh`

Cookie refresh. Rotates refresh token. 401 if revoked/expired.

### `POST /auth/logout`

Revokes current refresh token. Clears cookies.

### `GET /auth/csrf`

Returns `{ "csrf_token" }` (also in cookie). Dashboard sends `X-CSRF-Token`.

### `GET /auth/me`

`{ "id", "email", "role", "merchant_id", "customer_id" }`

## Merchants

### `GET /merchants/me`

Merchant profile including `fee_bps`. MERCHANT, ADMIN.

### `PATCH /merchants/me`

ADMIN or MERCHANT: `{ "name" }`. `fee_bps` ADMIN only.

## Customers

### `POST /customers`

MERCHANT. Body: `{ "email", "name" }`. 201 customer.

### `GET /customers`

MERCHANT: list own. Query `q`.

### `GET /customers/{id}`

MERCHANT own; CUSTOMER self; SUPPORT read.

## Orders

### `POST /orders`

`{ "customer_id", "amount_minor", "currency", "merchant_order_ref" }`

### `GET /orders`, `GET /orders/{id}`

Tenant-scoped.

## Payments

### `POST /payments`

Idempotency required.

```json
{
  "order_id": "uuid",
  "customer_id": "uuid",
  "amount_minor": 10000,
  "currency": "INR",
  "capture_method": "automatic"
}
```

201/200: payment resource (200 on idempotent replay).

Automatic capture: authorize then capture inside this request’s tx2 (two provider calls). Manual: stop at AUTHORIZED (or DECLINED/FAILED).

### `GET /payments`

Query: `status`, `customer_id`, `created_from`, `created_to`, `q` (id prefix). MERCHANT own; CUSTOMER own only; SUPPORT all (audited); ADMIN all.

### `GET /payments/{id}`

Includes `attempts`, `state_history`, latest provider response (redacted), `settled_at`.

### `POST /payments/{id}/capture`

Manual capture. Body optional empty. Full amount only. Idempotency required.

### `POST /payments/{id}/cancel`

CREATED or AUTHORIZED. Body: `{ "reason" }`. Idempotency required.

## Refunds

### `POST /payments/{id}/refunds`

Idempotency required. `{ "amount_minor", "currency" }`. 201 refund.

### `GET /refunds`, `GET /refunds/{id}`

Tenant filters. CUSTOMER: own payments only.

## Ledger

### `GET /ledger/accounts`

MERCHANT: own MERCHANT_PAYABLE + related customer clearing for own customers + read-only view of amounts that touch the merchant (not PLATFORM_CASH total as a funding source — **MERCHANT sees MERCHANT_PAYABLE and journals for their payments**; PLATFORM_CASH / FEE_REVENUE / PAYMENT_CLEARING / REFUND_PAYABLE are ADMIN). SUPPORT: same as ADMIN but audited.

### `GET /ledger/accounts/{id}`

Balance + currency + code.

### `GET /ledger/journals`

Filter `source_type`, `source_id`, `journal_type`, `payment_id`. Entries embedded or `GET /ledger/journals/{id}`.

### `GET /ledger/reconciliation`

ADMIN/SUPPORT: `{ "mismatches": [ { "account_id", "cached_balance_minor", "sum_minor" } ], "checked_at" }`.

No POST that mutates journals.

## Developers

### `POST /api-keys`

`{ "name" }`. 201 `{ "id", "prefix", "token", "name" }` — `token` **once**.

### `GET /api-keys`

List prefix, name, status, last_used_at. Never hash or token.

### `POST /api-keys/{id}/revoke`

### `POST /webhook-endpoints`

`{ "url", "event_types": ["PaymentCaptured", ...] }`. 201 includes `secret` once.

### `GET /webhook-endpoints`, `GET /webhook-endpoints/{id}`

No secret. Optional `secret_hint` last 4 for MERCHANT; omitted for SUPPORT.

### `POST /webhook-endpoints/{id}/rotate-secret`

New secret once.

### `GET /webhook-endpoints/{id}/deliveries`

### `POST /webhook-deliveries/{id}/retry`

MERCHANT, ADMIN.

## Admin

Role ADMIN unless noted. Profile `dev`/`demo` for failures.

- `GET /admin/merchants`, `PATCH /admin/merchants/{id}`
- `GET /admin/users`
- `GET /admin/provider-settings`, `PUT /admin/provider-settings` (default mock mode)
- `POST /admin/failures/{scenario}` `{ "enabled": true }` — scenarios per SPEC §13
- `GET /admin/audit-logs`
- `POST /admin/seed/demo-transactions` — uses real payment APIs as the demo merchant (optional; dashboard “generate test transactions” may call merchant payment APIs instead)

## Reliability (dashboard)

Authenticated MERCHANT/ADMIN/SUPPORT:

- `GET /reliability/health` — aggregates actuator + worker heartbeats
- `GET /reliability/metrics` — selected gauges (lag, outbox backlog, UNKNOWN count, webhook success) **without** tenant IDs in labels

Public: `GET /actuator/health` (liveness/readiness). Prometheus: management port `/actuator/prometheus`.

## Payment resource shape

```json
{
  "id": "uuid",
  "merchant_id": "uuid",
  "customer_id": "uuid",
  "order_id": "uuid",
  "amount_minor": 10000,
  "authorized_amount_minor": 10000,
  "captured_amount_minor": 10000,
  "currency": "INR",
  "status": "CAPTURED",
  "capture_method": "automatic",
  "settled_at": null,
  "authorization_expires_at": "2026-12-24T00:00:00Z",
  "created_at": "2026-12-23T00:00:00Z",
  "attempts": [],
  "state_history": []
}
```

## Mock provider (internal)

Not a public merchant API. `ProviderClient`:

- `authorize(amount, idempotencyKey, mode)`
- `capture(providerReference, idempotencyKey, mode)`
- `refund(providerReference, amount, idempotencyKey, mode)`
- `status(providerReference)` → `{ processed, outcome }`

Used by payment/refund modules and reconciliation.

## Frontend routes (phase 8)

Map to the APIs above: `/`, `/login`, `/register`, `/overview`, `/payments`, `/payments/[id]`, `/ledger`, `/refunds`, `/developers`, `/reliability`, `/admin`. Protected via session cookie.
