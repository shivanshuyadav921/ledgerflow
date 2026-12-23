# Performance Report

## Status

`k6/payments-smoke.js` is provided for benchmarking `GET /api/v1/payments`, payment creation, capture, and idempotency storms against the Docker Compose stack.

No synthetic or unmeasured RPS/latency numbers are reported here because Docker Desktop was not running in the build environment to execute `k6` against live containers.

To run the benchmark locally once `docker compose up -d --build` is healthy:

```bash
docker run --rm --network host -e BASE_URL=http://localhost:8080/api/v1 -e API_KEY=lf_live_... -v $(pwd)/k6:/scripts grafana/k6:2.4.0 run /scripts/payments-smoke.js
```
