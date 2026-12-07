# Upwork portfolio entry

## Title

Spring Boot Bulk CSV Import with Live WebSocket Progress and Resume

## Case study

**Problem:** Importing a large CSV in one HTTP request times out, holds the file in memory and gives users no feedback or list of rejected rows.

**Solution:** Uploads return 202 and are streamed to disk. A bounded worker pool validates rows and commits 1,000-row chunks with JDBC batching and a checkpoint in the same transaction. Progress is pushed over STOMP only to the job owner or an admin. Jobs can be cancelled, failed rows download as CSV, and restarted jobs resume without duplicates.

**Results:** 200,000 rows processed in a median 3.50 s (57,176 rows/s) on a developer workstation; 43 backend tests against real PostgreSQL plus Playwright end-to-end tests.

**Stack:** Java 21, Spring Boot 3.5, PostgreSQL, React, TypeScript, Docker.

## Skill tags

1. Spring Boot
2. Java
3. WebSocket
4. PostgreSQL
5. React

## Media to upload

| Order | File | Content |
|---|---|---|
| Cover | `docs/cover.png` | UI during a 200,000-row import (1600x1200) |
| Image 2 | `docs/screenshot-admin-jobs.png` | Admin view of all jobs: completed, cancelled and failed imports (1600x1200) |
| Image 3 | `docs/sequence.png` | Sequence diagram of upload, chunked processing, progress and error report |
| Image 4 | `docs/architecture.png` | Architecture diagram of the docker compose stack |
| Video | `docs/demo.mp4` | About 48 s: login, upload, live progress, error CSV download (1600x1200, H.264) |

Note for the listing: the media was recorded with the disclosed demo throttle (`IMPORT_DEMO_THROTTLE_PER_CHUNK=130ms`),
so rows/s values visible in the images and video are not performance figures. Performance figures come from
`bench/results.md`.
