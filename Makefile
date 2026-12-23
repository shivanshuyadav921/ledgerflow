.PHONY: up down logs verify backend-test frontend-verify

up:
	docker compose up -d --build

down:
	docker compose down -v

logs:
	docker compose logs -f --tail=100

backend-test:
	cd backend && mvn test

frontend-verify:
	cd frontend && npm ci && npm run typecheck && npm run build

verify:
	cd backend && mvn test-compile
	cd backend && mvn test -Dgroups="!integration"
	cd frontend && npm run typecheck
