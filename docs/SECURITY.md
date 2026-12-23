# Security

Permission matrix, threat model, and control requirements for LedgerFlow. Tests in phase 2+ must fail if a row in the matrix is violated.

Passwords: **Argon2id** (`Argon2PasswordEncoder`). API keys: high-entropy secret, SHA-256 hash at rest, prefix for lookup, shown once, revocable. Webhook secrets: generated, shown once, encrypted at rest (AES-GCM with key from env `LEDGERFLOW_CRYPTO_KEY`), HMAC-SHA256 over `timestamp + "." + rawBody`, 5-minute skew, `event_id` replay uniqueness per endpoint.

## Roles

| Role | Tenant | Intent |
| --- | --- | --- |
| ADMIN | none (platform) | Operate the platform |
| MERCHANT | own `merchant_id` | Run the business and developers portal |
| CUSTOMER | own `customer_id` (and its merchant) | Read own payments and refunds |
| SUPPORT | none | Read-only investigation; every read audited; **no secrets** |

Public registration creates MERCHANT + merchant row. CUSTOMER users are created by the merchant (or admin seed), not public sign-up.

## Permission matrix

Legend: **C** create, **R** read, **U** update, **D** delete/revoke, **—** denied, **own** limited to tenant/self, **redacted** no secrets.

| Resource / action | ADMIN | MERCHANT | CUSTOMER | SUPPORT |
| --- | --- | --- | --- | --- |
| Register / login / logout / refresh | C public | C public | login if provisioned | login if provisioned |
| `GET /auth/me` | R | R | R | R |
| Merchant profile read | all | own | — | all audited |
| Merchant `fee_bps` change | U | — | — | — |
| Merchant name | U | U own | — | — |
| Users list | R | own merchant users | — | R audited, no password hashes |
| Customers C | C any merchant (admin tools) | C own | — | — |
| Customers R | all | own | self | all audited |
| Customers U | U | U own | — | — |
| Orders C | — (use merchant) | C own | — | — |
| Orders R | all | own | — | all audited |
| Payments C (authorize/capture/cancel) | — | C own | — | — |
| Payments R | all | own | own payments | all audited |
| Refunds C | — | C own | — | — |
| Refunds R | all | own | own | all audited |
| Ledger MERCHANT_PAYABLE / own journals | all | own | — | all audited |
| Ledger PLATFORM_CASH, FEE_REVENUE, PAYMENT_CLEARING, REFUND_PAYABLE | R | — | — | R audited |
| Ledger post / mutate | — | — | — | — |
| Reconciliation report | R | — | — | R audited |
| API keys C / R / revoke | merchant’s keys via admin? **ADMIN R/revoke, no create for other tenants’ live tokens unless impersonation exists — v1: ADMIN R list prefixes + revoke; MERCHANT CRUD own** | CRUD own | — | R prefixes only, audited |
| Webhook endpoints C/U/retry | ADMIN retry | CRUD own | — | R no secret |
| Webhook secret plaintext | never after create | once on create/rotate | — | never |
| Audit logs | R all | R own merchant | — | R all (cannot disable) |
| Provider settings / failure injection | U (dev/demo) | — | — | — |
| Generate test transactions | via APIs | own APIs | — | — |
| Actuator Prometheus | network-restricted | — | — | — |

Impersonation is **out of scope**. ADMIN does not get a merchant session cookie for another tenant; they use admin routes.

### Tenant isolation (must test)

For payments, customers, orders, refunds, API keys, webhooks, ledger views: a MERCHANT token for tenant A must receive **404** (not 403) for tenant B’s IDs to avoid existence leaks where practical; **403** is acceptable if 404 would lie about collection-level filters. Cross-tenant **create** referencing B’s `customer_id` is 404/422. SUPPORT cannot pass `X-Merchant-Id` to mutate.

CUSTOMER cannot list the merchant’s other customers’ payments.

## Session and CSRF

- Access JWT: 10 minutes, httpOnly, `Secure`, `SameSite=Lax` (Strict if same-site only).
- Refresh: 7 days, httpOnly, `Secure`, `SameSite=Strict`, rotating; reuse of an old refresh revokes the family.
- CSRF: double-submit cookie + `X-CSRF-Token` on cookie-authenticated POST/PATCH/PUT/DELETE. Bearer API keys skip CSRF.
- CORS: allowlist dashboard origin; credentials true. API-key clients do not need CORS for server-side calls.

## Rate limits

| Route class | Limit (starting point) | Redis down |
| --- | --- | --- |
| Login / register | strict (e.g. 5 / min / IP) | **fail closed** (503) |
| Financial POST | per merchant | fail **open** with local in-memory fallback optional; document. Spec: open elsewhere if Redis down |
| Reads | looser | fail open |

Profile `idempotency-storm` disables HTTP rate limits.

Request size: `spring.servlet.multipart` unused; max JSON body 256 KiB.

## Webhooks and SSRF

- Scheme **https** only (http allowed solely for `ledgerflow.webhooks.allow-loopback=true` in `dev` against the Compose receiver).
- Resolve DNS, then reject: loopback, link-local, ULA/private RFC1918, metadata `169.254.169.254`, IPv6 equivalents, DNS rebinding (resolve again before connect).
- Redirects: re-validate URL and resolved address; max 3 redirects.
- HMAC: `X-Ledgerflow-Signature: t=unix,v1=hex`. Reject if `|now - t| > 300s`. Replay: reject duplicate `(endpoint_id, event_id)` that already succeeded; deliveries table unique.
- Manual retry allowed; does not mint a new event_id.

## Threat model (STRIDE)

| ID | Threat | Asset | Mitigation | Test |
| --- | --- | --- | --- | --- |
| S1 | Spoof merchant API | Payments | Hashed keys, prefix lookup, TLS in Compose (phase 11 may stay HTTP local — document as local-only) | 401 bad key |
| S2 | Stolen dashboard cookie | Session | httpOnly, short JWT, rotation, logout revoke | stolen refresh reuse |
| T1 | Tamper ledger rows | Journals | Triggers + revoked UPDATE/DELETE; migrate ≠ app role | DB tests |
| T2 | Tamper webhook body | Merchant | HMAC + timestamp | bad signature 401 |
| R1 | Replay webhook | Merchant | event_id unique | replay rejected |
| R2 | Replay captured Idempotency-Key with new body | Money | hash compare 409 | test |
| I1 | IDOR other merchant payment | Tenant | merchant_id predicate on every query | cross-tenant 404 |
| I2 | SUPPORT sees API token | Secrets | never stored; list redacted | matrix test |
| I3 | Metric label cardinality / PII | Ops | no merchant/payment ids on metrics | ArchUnit / review |
| D1 | Login brute force | Auth | rate limit fail closed | 429 / 503 |
| D2 | Redis down bypasses login limit | Auth | fail closed | test with Toxiproxy |
| E1 | SSRF via webhook URL | Cloud metadata | HTTPS + deny lists after DNS | SSRF tests |
| E2 | Failure injection in prod | Integrity | flag off except dev/demo; ADMIN only | profile test |
| E3 | Log injection / secret leak | Logs | JSON structured; never log Authorization, cookies, webhook secrets, raw keys | review + tests on logger filter |

## Secrets

| Secret | Where |
| --- | --- |
| `POSTGRES_PASSWORD`, app JDBC password | `.env` / Compose secrets; `.env.example` placeholders |
| `LEDGERFLOW_JWT_SECRET` | env, 256-bit |
| `LEDGERFLOW_CRYPTO_KEY` | webhook secret encryption |
| Redis password | optional for local |
| Grafana admin | env |

No secrets in git. `.gitignore` `.env`.

## Audit

`audit_logs` on: login success/failure, API key create/revoke, webhook secret rotate, SUPPORT reads of payments/ledger, admin failure inject, merchant suspend. Append-only.

## Known non-goals (phase 0)

- Public internet hardening of local Compose HTTP.
- WAF, HSM, PCI DSS certification (simulated PAN-less processor).
- Merchant payouts and bank account data.

Critical issues found later must be listed here; phase 11 DoD includes “no known critical security issues.”
