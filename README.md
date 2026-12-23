# LedgerFlow

Distributed payment processing and transaction infrastructure (**simulated**). Merchants, customers, and orders; authorize, capture, decline, cancel, settle, and refund; a database-enforced double-entry ledger; transactional outbox + Kafka events; HMAC-signed webhooks with SSRF protection; Prometheus/Grafana observability; and admin failure simulation.

## One-Command Startup

Copy `.env.example` to `.env` (optional; defaults work for local dev) and start the full stack with Docker Compose:

```bash
cp .env.example .env
docker compose up -d --build
```

Services:
- **Dashboard (Next.js 16.5.3):** `http://localhost:3000`
- **Backend API (Spring Boot 4.2.1):** `http://localhost:8080/api/v1`
- **Swagger / OpenAPI UI:** `http://localhost:8080/swagger-ui.html`
- **Grafana:** `http://localhost:3001` (`admin` / `admin`)
- **Prometheus:** `http://localhost:9090`

### Demo Credentials (`dev` profile)
- **Merchant:** `merchant@ledgerflow.dev` / `MerchantPass123!`
- **Admin:** `admin@ledgerflow.dev` / `AdminPass123!`
- **Support:** `support@ledgerflow.dev` / `SupportPass123!`

## Verification

```bash
make verify
```

## Documentation

| Document | Contents |
| --- | --- |
| [AGENTS.md](AGENTS.md) | Working rules and financial invariants |
| [docs/SPEC.md](docs/SPEC.md) | Frozen product specification (sections 1–18) |
| [docs/VERSIONS.md](docs/VERSIONS.md) | Pinned versions and image tags |
| [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) | Modular monolith, workers, module boundaries |
| [docs/DATABASE_DESIGN.md](docs/DATABASE_DESIGN.md) | Schema, constraints, ER diagram |
| [docs/API_DOCUMENTATION.md](docs/API_DOCUMENTATION.md) | REST contract |
| [docs/SECURITY.md](docs/SECURITY.md) | Threat model and permission matrix |
| [docs/TESTING.md](docs/TESTING.md) | Test suites and commands |
| [docs/FAILURE_ANALYSIS.md](docs/FAILURE_ANALYSIS.md) | Failure injection scenarios |
| [docs/PERFORMANCE_REPORT.md](docs/PERFORMANCE_REPORT.md) | k6 benchmark instructions |
| [docs/TODO.md](docs/TODO.md) | Phased work and acceptance gates |
| [docs/DEVELOPMENT_LOG.md](docs/DEVELOPMENT_LOG.md) | Implementation log and locked resolutions |
