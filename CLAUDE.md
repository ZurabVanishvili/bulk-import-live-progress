# CLAUDE.md — working rules for this repository

## Stack
- Java 21, Spring Boot 3.5.x (not 4.x), Maven wrapper (`backend/mvnw`), PostgreSQL 16, Flyway.
- Tests: JUnit 5, AssertJ, REST Assured, Testcontainers (real PostgreSQL; no H2, no persistence mocks).
- Frontend: React 18 + TypeScript + Vite, `@stomp/stompjs`, Playwright for e2e.
- Docker Compose (project `bulk-import`), GitHub Actions running `./mvnw verify`.

## Code style
- Layered: controller -> service -> repository. Records for DTOs. Never return persistence rows/entities from the API.
- Constructor injection only. Bean Validation on inputs. Errors as RFC 7807 `ProblemDetail`.
- Simple, production-quality code. No speculative abstractions.

## Data and numbers
- Synthetic data only. No real company, employer or bank names.
- Never invent numbers. Every metric in README/docs must come from a script in this repo that was actually run.
  If it could not be run, write `[PLACEHOLDER: what/how to measure]`.
- Benchmarks: record the machine (CPU, cores, RAM, Docker memory, OS) in `bench/results.md`, run at least 3 times,
  report the median run plus min/max. The demo throttle must never be enabled for benchmarks.

## Git
- Small conventional commits (`feat:`, `fix:`, `test:`, `docs:`, `chore:`, `ci:`), one logical change each.
- No AI/attribution trailers. Repo-local identity only.
- Every fix ships with a test that fails before and passes after.
- `cd backend && ./mvnw verify` must pass before work is considered done.

## Secrets
- Nothing secret is committed. Demo passwords come from env (`.env.example` documents the demo defaults).

## Local ports (docker compose)
- Backend 8082, frontend (nginx) 8083, PostgreSQL 5435. Always `docker compose down -v` after smoke tests.
