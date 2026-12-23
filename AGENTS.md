# Agent working agreement

LedgerFlow is a simulated payment processor and double-entry ledger. Quality bar: an internship portfolio that survives a hostile engineering interview.

This file is binding for every implementation phase. The product spec is [docs/SPEC.md](docs/SPEC.md). Locked design decisions live in [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md), [docs/DATABASE_DESIGN.md](docs/DATABASE_DESIGN.md), [docs/API_DOCUMENTATION.md](docs/API_DOCUMENTATION.md), [docs/SECURITY.md](docs/SECURITY.md), and [docs/DEVELOPMENT_LOG.md](docs/DEVELOPMENT_LOG.md). Versions are pinned in [docs/VERSIONS.md](docs/VERSIONS.md). Phase work is gated in [docs/TODO.md](docs/TODO.md).

## How to work

1. Read this file and `docs/SPEC.md` before changing financial, auth, or event code.
2. Follow the current phase in `docs/TODO.md`. Do not skip a gate.
3. Prefer tests as evidence. If something cannot be completed, document why in `docs/DEVELOPMENT_LOG.md` and `docs/TODO.md`. Do not claim it works.
4. When stuck: reproduce the failure with a test. State the root cause with evidence before changing production code. **Do not loosen the test.**
5. Do not add TODOs, `FIXME`, or stubbed success in financial paths (payments, refunds, ledger postings, idempotency, settlement, outbox, webhooks).
6. Do not swallow exceptions. No empty `catch`. No `e.printStackTrace()` as error handling.
7. Do not invent performance numbers, deployment claims, or “all tests pass” without a command you ran.
8. After a phase, a separate review chat must not be used as an excuse to hide defects. Rank findings; fix them in the next implementation chat if the gate failed.

## Architecture constraints

- Modular monolith plus worker processes from **one** codebase and **one** JAR. No microservices.
- Spring Modulith packages under `com.ledgerflow`. ArchUnit and Modulith verify module boundaries in CI.
- Application code never `UPDATE`s or `DELETE`s ledger journals or entries. The database rejects that even if the app is wrong.
- The app DB role is not the Flyway/migration role.
- Never claim end-to-end exactly-once delivery. Outbox + Kafka is at-least-once; consumers dedupe.
- Metric labels must not include merchant IDs or payment IDs.
- Failure injection is admin-only and disabled outside `dev` / `demo` profiles.

## Financial invariants

- Amounts are integer **paise**. Currency is carried as ISO 4217 (`INR` first).
- Every journal balances (sum of debits equals sum of credits) or the transaction aborts.
- Unique `(source_type, source_id, journal_type)` prevents double posting.
- Idempotency-Key is required on every financial mutation.
- Capture is the full authorized amount only.
- Fees are not returned on refund. `MERCHANT_PAYABLE` may go negative; show it honestly.

## Testing

- CI runs `make verify`.
- Integration tests use Testcontainers (real Postgres and Kafka), not in-memory stand-ins for ledger or outbox.
- The 100-request idempotency test uses profile `idempotency-storm` to disable rate limits **only** for that test.
- Property-based tests must be able to fail if an invariant is broken.

## Docs hygiene

- Pin exact versions and image tags. Do not use floating `latest` in Compose.
- If the spec is ambiguous, record the resolution in `docs/DEVELOPMENT_LOG.md` and implement that resolution consistently. Do not silently pick a different one later.
