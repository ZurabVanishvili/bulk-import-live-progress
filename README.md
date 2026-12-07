# bulk-import-live-progress

[![CI](https://github.com/ZurabVanishvili/bulk-import-live-progress/actions/workflows/ci.yml/badge.svg)](https://github.com/ZurabVanishvili/bulk-import-live-progress/actions/workflows/ci.yml)

CSV bulk import for a Spring Boot + React application: uploads are streamed to disk, parsed row by row,
validated, written in chunked transactions with a persisted checkpoint, and reported live to the browser
over STOMP/WebSocket. Jobs can be cancelled, survive an application restart and resume without duplicates.

![UI during a 200,000-row import](docs/cover.png)

## 1. Summary

**Problem.** Importing a large CSV inside a single HTTP request either times out, holds the whole file in
memory, or leaves a half-written table when row 150,000 turns out to be broken. Users see a spinner and no
idea how far the import got or which rows were rejected.

**Solution.** The upload returns `202 Accepted` immediately. A bounded worker pool stream-parses the staged
file and commits it in chunks of 1,000 rows (configurable). Each chunk writes valid rows with JDBC batching,
stores per-row validation errors and advances the checkpoint in the same transaction. Progress
(`processed, total, failed, rowsPerSec, status`) is pushed after every chunk to
`/user/queue/imports/{jobId}`, and only the job owner (or an admin) may subscribe. Invalid rows are
downloadable as an error CSV (`row, field, reason`).

**Result.** On the developer workstation described in [bench/results.md](bench/results.md), the 200,000-row
synthetic file (4,098 invalid rows) was processed in a median of 3.50 s (57,176 rows/s) by the
docker compose stack. A restart in the middle of an import is covered by an integration test that resumes
the job and asserts that no row is inserted twice.

## 2. Architecture

![Architecture](docs/architecture.png)

Sequence of an import (source: [docs/sequence.mmd](docs/sequence.mmd)):

![Sequence diagram](docs/sequence.png)

| Concern | Where |
|---|---|
| Upload staging + line count | `backend/.../imports/UploadStorage.java` |
| Chunked transactions, JDBC batches, checkpoint, cancel, shutdown | `backend/.../imports/ImportWorker.java` |
| Row validation | `backend/.../imports/CustomerRowValidator.java` |
| Owner-only STOMP subscriptions | `backend/.../imports/ImportSubscriptionInterceptor.java` |
| Startup recovery (RUNNING -> INTERRUPTED) | `backend/.../imports/ImportRecovery.java` |
| REST API + ProblemDetail errors | `backend/.../imports/ImportController.java`, `backend/.../web/ApiExceptionHandler.java` |
| Session login + SPA CSRF | `backend/.../config/SecurityConfig.java`, `SpaCsrfTokenRequestHandler.java` |
| Typed API client / STOMP hook | `frontend/src/api.ts`, `frontend/src/useProgressSocket.ts` |

### API

| Method | Path | Description |
|---|---|---|
| `POST` | `/api/imports` | multipart `file`; returns `202` + `{jobId, status, totalRows}`; `400` bad header/empty, `503` + `Retry-After` when the queue is full |
| `GET` | `/api/imports?page=0&size=20` | own jobs (all jobs for ADMIN), newest first |
| `GET` | `/api/imports/{id}` | job details; `403` for another user's job, `404` if unknown |
| `POST` | `/api/imports/{id}/cancel` | QUEUED/INTERRUPTED: cancelled at once; RUNNING: stops after the current chunk |
| `POST` | `/api/imports/{id}/resume` | INTERRUPTED only; continues after the checkpoint |
| `GET` | `/api/imports/{id}/errors` | `text/csv` with `row,field,reason` (row 1 = first line after the header) |
| `POST` | `/api/auth/login`, `/api/auth/logout` | form login / logout (session cookie) |
| `GET` | `/api/auth/me`, `/api/auth/csrf` | current user; masked CSRF token for the STOMP CONNECT frame |
| STOMP | `/ws`, subscribe `/user/queue/imports/{jobId}` | progress messages `{processed,total,failed,rowsPerSec,status}` |

All errors are RFC 7807 `application/problem+json`.

CSV format: `external_id,email,full_name,country_code,signup_date,credit_limit` (UTF-8, optional BOM).

## 3. Quick start

Requirements: Docker with Compose v2. Node.js 20+ for the generator, demo script and Playwright.

```bash
cp .env.example .env              # optional: change the demo passwords
docker compose up -d --build --wait
```

- UI: http://localhost:8083 (nginx serving the SPA and proxying `/api` and `/ws`)
- Backend: http://localhost:8082, PostgreSQL: `localhost:5435`
- Demo users: `alice` and `bob` (role USER, password `DEMO_USER_PASSWORD`, default `demo-user-pass`) and
  `admin` (role ADMIN, password `DEMO_ADMIN_PASSWORD`, default `demo-admin-pass`). These are demo
  defaults for a local stack; override them in `.env`.

Generate the 200,000-row file (fixed seed, ~2% invalid rows) and run the API demo:

```bash
node scripts/generate-customers.mjs          # -> data/customers-200k.csv, prints rows/invalid/sha256
./scripts/demo.sh                            # login -> upload -> follow progress -> download error CSV
```

Or open the UI, sign in as `alice` and drop `data/customers-200k.csv` on the upload area.

```bash
docker compose down -v                       # stop and remove containers and volumes
```

Local development without the frontend container: `docker compose up -d postgres backend`, then
`cd frontend && npm install && npm run dev` (http://localhost:5173, proxies to :8082).

### Demo throttle (disclosed)

The import finishes in a few seconds, which is too fast to show progress in a recording. The property
`app.import.demo-throttle-per-chunk` (env `IMPORT_DEMO_THROTTLE_PER_CHUNK`) sleeps after each committed chunk.
It is **`0ms` (off) by default**. The cover image, screenshots and `docs/demo.mp4` were recorded with
`IMPORT_DEMO_THROTTLE_PER_CHUNK=130ms`, so the rows/s values visible in them are throttled and are not
performance figures. `bench/bench.mjs` refuses to run when the throttle is not `0ms`.

## 4. How it is tested

```bash
cd backend && ./mvnw verify        # unit tests (Surefire) + Testcontainers integration tests (Failsafe)
```

Integration tests start the whole application on a random port against a real PostgreSQL 16 container
(Testcontainers; no H2, no mocked persistence), using small chunks (100 rows) so behaviour across chunk
boundaries is observable. HTTP calls go through REST Assured with a real session cookie and CSRF header;
WebSocket tests use a real `WebSocketStompClient`.

| Test | What it proves |
|---|---|
| `ImportHappyPathIT` | 5,000 rows are imported; the owner's STOMP subscription receives increasing progress on chunk boundaries and a final COMPLETED message with the right counts; list is paged and scoped |
| `ErrorReportIT` | invalid rows are skipped and the error CSV contains exactly the expected `row,field,reason` lines (including CSV quoting) |
| `CancelImportIT` | cancel stops a running job on a chunk boundary; committed rows = processed - failed; resume of a non-interrupted job is `409` |
| `FatalErrorIT` | an unterminated quote at row 170 fails the job; rows 101-140 that were already flushed in the open chunk are rolled back, rows 1-100 stay |
| `RestartRecoveryIT` | stops the application mid-import, starts a new instance on the same database: job becomes INTERRUPTED, resume completes it, no duplicate rows or errors |
| `AccessControlIT` | another user gets `403` for read/cancel/resume/errors; bob's STOMP SUBSCRIBE to alice's job gets an ERROR frame; admin can subscribe and receives progress; STOMP CONNECT without CSRF token is rejected |
| `QueueFullIT` | with 2 workers + 3 queue slots busy, the next upload gets `503` + `Retry-After` and leaves no job behind |
| `UploadValidationIT` | wrong header / empty file / header only -> `400` ProblemDetail; BOM accepted; `401` without session; `403` without CSRF header |
| `CustomerRowValidatorTest`, `UploadStorageTest` | field rules, line counting across buffer boundaries, BOM handling |

The final local `./mvnw verify` ran 23 unit tests and 20 integration tests, all passing.

End-to-end (Playwright, Chromium) against the running compose stack:

```bash
docker compose up -d --build --wait
cd frontend && npm install && npx playwright install chromium && npx playwright test
```

`frontend/e2e/happy-path.spec.ts` signs in, uploads a generated 60,000-row file, waits for COMPLETED via live
updates, checks the failed count and downloads the error CSV (2 tests). The same suite runs in GitHub
Actions in the `e2e` job (`docker compose up --wait` + Playwright).

## 5. Results

Measured with `node bench/bench.mjs` against the docker compose stack (throttle off, chunk size 1000,
JDBC batch 500), 1 warm-up + 5 measured runs. Full table, machine details and method:
[bench/results.md](bench/results.md).

| Metric (200,000 rows, 4,098 invalid) | Median run | Min | Max |
|---|---:|---:|---:|
| Processing time (server, `finishedAt - startedAt`) | 3.50 s | 3.45 s | 7.58 s |
| Throughput | 57,176 rows/s | 26,371 rows/s | 57,904 rows/s |
| End-to-end (upload start -> COMPLETED seen by client) | 3.71 s | 3.66 s | 7.70 s |

Machine: Intel Core i7-12700H (14 cores / 20 threads), 31.7 GiB RAM, Windows 11 Pro, Docker Desktop VM with
7.8 GiB; backend container limited to 768 MiB, PostgreSQL to 512 MiB. This is a developer workstation where
other workloads were running; the slow first measured run (7.58 s) is kept in the min/max.

## 6. Design decisions and trade-offs

- **Stage to disk, then stream-parse.** The multipart stream is copied to a storage directory (a Docker
  volume) while counting newlines, so `total` is known before parsing and the file never sits in memory.
  The file must survive restarts for resume. Trade-off: `total` counts lines, so quoted fields containing
  newlines make it an upper bound; the job's `total` is corrected to the processed count on completion.
- **Checkpoint in the chunk transaction.** Valid rows, row errors and `last_committed_row` commit together.
  Resume skips exactly the committed rows; the `customer` primary key `(job_id, row_number)` is a second
  guard against duplicates. Re-parsing the skipped prefix on resume costs some CPU but needs no byte offsets.
- **Fatal vs. row errors.** A row that fails validation is recorded and skipped. A structural failure
  (malformed CSV, database error) rolls back only the open chunk and marks the job FAILED; earlier chunks stay.
- **Cancel and shutdown between chunks.** Cancel sets a flag the worker checks after each commit. On
  shutdown the worker stops after the current chunk and leaves the job RUNNING, the same state a crash leaves;
  `ImportRecovery` marks such jobs INTERRUPTED before the web server accepts requests. Trade-off: this assumes
  a single application instance per database; several instances would need a lease/heartbeat per job.
- **Bounded executor.** Fixed workers and a bounded queue protect the database; a rejected upload returns
  `503` with `Retry-After` and its job row and staged file are removed.
- **JDBC instead of JPA for the hot path.** `JdbcTemplate.batchUpdate` with `reWriteBatchedInserts=true`
  turns batches into multi-row INSERTs; there is no persistence context to flush or clear.
- **Hand-written row validator.** Bean Validation is used for request parameters; per-row checks are plain
  code to keep allocation low on 200k rows and to produce field-level messages for the error CSV.
- **STOMP security.** CONNECT needs the HTTP session and a CSRF token (masked token from `/api/auth/csrf`);
  a `ChannelInterceptor` allows SUBSCRIBE to `/user/queue/imports/{id}` only for the owner or ADMIN.
  Progress is sent to every user holding such a subscription (looked up in `SimpUserRegistry`), which is
  how an admin watching someone else's job receives updates. The in-memory simple broker is enough for one
  instance; scaling out would need a broker relay (e.g. RabbitMQ STOMP).
- **SPA CSRF.** `CookieCsrfTokenRepository.withHttpOnlyFalse()` plus the SPA request handler from the Spring
  Security 6 reference; the cookie is re-issued after login so the first POST after sign-in works.
- **Error report from the database.** Errors are stored per chunk (so they roll back with it) and streamed
  with a server-side cursor; a large error report does not load into memory.
- **Not included:** deduplication of customers across imports (each job writes its own rows), retries for
  transient database errors, and multi-instance coordination.

## 7. Tech stack

- Backend: Java 21, Spring Boot 3.5.16 (Web, WebSocket/STOMP, Security, JDBC, Validation, Actuator),
  Flyway, PostgreSQL 16, Apache Commons CSV
- Tests: JUnit 5, AssertJ, REST Assured, Testcontainers, Awaitility, Spring `WebSocketStompClient`; Playwright
- Frontend: React 18, TypeScript, Vite, `@stomp/stompjs`, ESLint
- Infrastructure: Docker Compose (PostgreSQL, backend, nginx), GitHub Actions
- Tooling: Mermaid CLI for diagrams, `ffmpeg-static` for the demo video

### Media

- `docs/cover.png` (1600x1200), `docs/screenshot-admin-jobs.png` (1600x1200), `docs/demo.mp4` (1600x1200, H.264)
- Regenerate with the throttled stack:
  ```bash
  docker compose down -v && IMPORT_DEMO_THROTTLE_PER_CHUNK=130ms docker compose up -d --build --wait
  cd frontend && npm install && npx playwright install chromium && npm run media
  cd .. && docker compose down -v
  ```
  `npm run media` records the browser with Playwright, converts the WebM to MP4 with
  `ffmpeg -c:v libx264 -preset veryfast -pix_fmt yuv420p` (ffmpeg-static) and checks image sizes
  (`frontend/scripts/verify-media.mjs`).
