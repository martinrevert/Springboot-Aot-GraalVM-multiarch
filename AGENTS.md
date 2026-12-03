# AGENTS.md — AI Agent Operational & Architectural Guide

This file is the authoritative reference for AI coding agents working on **Movie Notifier** (`martinrevert/Springboot-Aot-GraalVM-multiarch`). Read this before making code, workflow, Docker, or infrastructure changes.

---

## 1. Project Overview

**Movie Notifier** is a full-stack, ARM64-first movie release alerting platform designed to run with minimal memory footprint on edge hardware (Raspberry Pi 4 / ARM64 Docker host):

- **Backend (`/`)**: Java 25 + Spring Boot `4.0.4` + GraalVM Native Image (`org.graalvm.buildtools.native` `0.11.1`), Virtual Threads enabled, Hibernate/JPA on MariaDB, Firebase Admin SDK `9.4.3` (FCM push notifications), dynamic runtime config persisted in DB, in-memory rotating log buffer with SSE streaming.
- **Web Dashboard (`frontend/`)**: Kotlin/JS `2.4.10` + Kobweb `0.25.1` + Compose HTML, exported as a static site and served by `nginx:1.27-alpine` on host port **`5000`** (`:80` inside container), acting as a same-origin reverse proxy to the backend on a shared Docker network.
- **Documentation**:
  - `README.md` (English, default) & `README.es.md` (Spanish): High-level, recruiter-friendly product summary. **Do NOT put low-level technical configs, curl commands, or infra runbooks here.**
  - `TECHNIC.md` (English, default) & `TECHNIC.es.md` (Spanish): Complete technical architecture, API reference, build/dev instructions, CI/CD, and deployment docs. Keep both languages synchronized when technical behavior changes.

---

## 2. Mandatory Prohibitions (Non-Negotiable Rules)

Violating any of the rules below causes production outages, secret loss, branch divergence, or ARM64 crashes:

1. **NEVER push automated commits to `master` or `development` from CI/CD.**
   - `master` and `development` MUST remain strictly human-managed and free of bot commits so they never diverge after releases.
   - CI/CD publishes pinned Compose manifests **exclusively** to the orphan **`deploy`** branch via `git worktree` (with retry loop).
2. **NEVER create GitHub Releases.**
   - Do **not** add `softprops/action-gh-release`, `gh release create`, or release binary uploads to any workflow.
   - Publish Docker container packages to GHCR only. (Annotated Git tags `vX.Y.Z` are kept purely for automatic SemVer calculation—they do not create GitHub Releases.)
3. **NEVER change the web dashboard host port from `5000`.**
   - The web dashboard is ALWAYS exposed on port **`5000`** (`${WEB_PORT:-5000}:80` in `docker-compose.web.yml`, `http://localhost:5000` in dev & backend `app.cors.allowed-origins`). Never switch it to `8080`.
4. **NEVER overwrite Portainer stack environment variables / secrets.**
   - **CRITICAL PORTAINER API TRAP**: Calling `StackUpdateGit` without `Env` **wipes `Env` to `null`** on that stack!
   - NEVER call `StackUpdateGit` on `movie-notifier-stack` (ID `30`) without knowing all secrets, and **NEVER** send `[REDACTED]` sentinel values back to Portainer.
   - To switch Git refs or redeploy a Portainer stack while preserving stored `Env` and credentials, use **`StackGitRedeploy`** (omitting `Env`, passing `endpointId: 2` and optional `RepositoryReferenceName` / `RepullImageAndRedeploy: true`).
   - Always verify Portainer mutations out-of-band (`StackInspect` checking `CurrentDeploymentInfo.ConfigHash` and `Env[].name` + `docker_proxy` `/containers/json` + live HTTP checks on functional endpoints, not just `/health`).
5. **NEVER commit or bake secrets into Git or Docker images.**
   - `serviceAccountKey.json` and `src/main/resources/application-local.properties` must stay ignored (`.gitignore`, `.dockerignore`).
   - In production, `serviceAccountKey.json` is mounted read-only (`:ro`) via the external Docker volume `firebase_secret_vol` at `/run/secrets/serviceAccountKey.json`.
6. **NEVER break Raspberry Pi 4 (ARMv8.0 / Cortex-A72) native-image compatibility.**
   - Always keep `-PnativeArmMarch=compatibility` (`ARM64_MARCH=compatibility`) for ARM64 GraalVM native builds. Removing it emits ARMv8.1 `LSE` instructions that crash immediately on Raspberry Pi 4.
7. **NEVER break GraalVM AOT / Native Image reachability.**
   - When adding new DTOs, JPA entities, Jackson-serialized records/classes, or reflective libraries, verify compatibility with Spring AOT + GraalVM Native Image and register reflection hints in `NativeHintsConfig.java` or `src/main/resources/META-INF/native-image/` if required.
8. **NEVER use GNU-only `sed` flags in Alpine Dockerfiles.**
   - `frontend/Dockerfile` uses `nginx:1.27-alpine` (BusyBox `sed`). Flags like `/i` (case-insensitive) fail at build time. Use POSIX/BusyBox-compatible expressions only.
9. **NEVER remove `<meta name="mn-api-base" content="">` injection from `frontend/Dockerfile`.**
   - `ApiClient.kt` defaults to `http://localhost:10000` when opened on `localhost`/`127.0.0.1` (for local Kobweb dev) **unless** `<meta name="mn-api-base" content="">` is present. Without this injection, running the Nginx container locally on `localhost:5000` bypasses the Nginx proxy and fails on CORS/admin headers.
10. **NEVER set `spring.jpa.hibernate.ddl-auto` to `create` or `create-drop` in production.**
    - Clearing `notified_movies` causes the poller to re-broadcast duplicate FCM push notifications to every subscriber. Keep `update`.

---

## 3. CI/CD & GitOps Pipeline (Option A — Orphan `deploy` Branch)

### Branching & Release Flow
```text
development ──(PR / merge)──► master (bot-free!)
                                 │
          ┌──────────────────────┴──────────────────────┐
          ▼ (backend/root changes)                      ▼ (frontend/** or docker-compose.web.yml)
release-arm64.yml                               release-web-arm64.yml
(ubuntu-24.04-arm)                              (ubuntu-latest + QEMU/Buildx)
  1. Resolve SemVer from v*.*.* Git tags          1. Export Kobweb static site
  2. ./gradlew test + nativeCompile (arm64)       2. Build multi-arch Nginx image
  3. Push ghcr.io/martinrevert/movie-notifier     3. Push ghcr.io/martinrevert/movie-notifier-web
     :<semver> & :latest                             :<short-sha> & :latest
  4. git worktree -> push docker-compose.yml      4. git worktree -> push docker-compose.web.yml
     to orphan branch `deploy` (5 retries)           to orphan branch `deploy` (5 retries)
  5. Push Git tag v<semver> (NO GitHub Release)
          │                                             │
          └──────────────────────┬──────────────────────┘
                                 ▼
                    orphan branch `deploy`
               (docker-compose.yml + docker-compose.web.yml)
                                 │
                   Portainer GitOps (polls every 5m)
               ┌─────────────────┴─────────────────┐
               ▼                                   ▼
   movie-notifier-stack (ID 30)        movie-notifier-web (ID 31)
```

### Workflow Path Scoping
- **`.github/workflows/release-arm64.yml`**: Triggered on push to `master` (ignoring `frontend/**`, `docker-compose.web.yml`, `.github/workflows/release-web-arm64.yml`), `v*.*.*` tags, or `workflow_dispatch`.
- **`.github/workflows/release-web-arm64.yml`**: Triggered on push to `master` matching `frontend/**`, `docker-compose.web.yml`, or `.github/workflows/release-web-arm64.yml`, or `workflow_dispatch`.
- Both workflows honor `[skip ci]` in the head commit message.
- On `master`/`development`, `docker-compose.yml` and `docker-compose.web.yml` stay as clean `:latest` templates; only the `deploy` branch carries pinned immutable tags (`0.4.0`, `de50509`, etc.).

---

## 4. Production Infrastructure Reference (Portainer)

- **Host / Endpoint**: Portainer Endpoint ID `2` (`local`, Docker Standalone, LAN IP `192.168.86.29`).
- **GitOps Source**: Source ID `2` (`https://github.com/martinrevert/Springboot-Aot-GraalVM-multiarch`, polling interval `5m`).
- **Shared Docker Network**: `movie-notifier-stack_default` (created by stack `30`, referenced as external `backend_net` by stack `31`).
- **Live Verification Endpoints**:
  - `http://192.168.86.29:5000/` — Kobweb dashboard HTML
  - `http://192.168.86.29:5000/web-health` — Nginx liveness probe (`200 OK`)
  - `http://192.168.86.29:5000/health` — Proxied backend health (`{"status":"UP"}`)
  - `http://192.168.86.29:5000/api/dashboard` — Proxied backend summary (proves DB + polling + version)

| Stack Name | Stack ID | Compose File | Git Ref | Ports | Env Vars |
| :--- | :---: | :--- | :--- | :--- | :--- |
| `movie-notifier-stack` | `30` | `docker-compose.yml` | `refs/heads/deploy` | `127.0.0.1:10000:10000` | `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD` (redacted in MCP), optional `APP_ADMIN_TOKEN` |
| `movie-notifier-web` | `31` | `docker-compose.web.yml` | `refs/heads/deploy` | `5000:80` | `WEB_PORT=5000`, `BACKEND_UPSTREAM=http://movie-notifier:10000`, `BACKEND_NETWORK=movie-notifier-stack_default`, optional `ADMIN_API_TOKEN` |

---

## 5. Architecture & Codebase Map

### Backend (`src/main/java/ar/com/martinrevert/movienotifier/`)
- **`config/`**:
  - `AdminApiAuthFilter.java`: Constant-time shared-token check (`X-Admin-Token` or `Authorization: Bearer`) when `app.admin.token` is non-empty. Protects `/api/dashboard/**`, `/api/config/**`, `/api/logs/**`, and `GET /api/movies`. Leaves `/health`, `/api/subscriptions/**`, and `/api/movies/recent` public for mobile clients.
  - `CorsConfig.java`: Configures CORS origins from `app.cors.allowed-origins` (default `http://localhost:5000,http://127.0.0.1:5000`).
  - `DataSourceConfig.java`, `FirebaseConfig.java`, `RestClientConfig.java`, `SchedulingConfig.java`, `TimeConfig.java`, `NativeHintsConfig.java`.
- **`controller/`**:
  - `HealthController`: `GET /health` (lightweight probe without Spring Actuator overhead).
  - `SubscriptionController`: `POST /api/subscriptions/subscribe`, `POST /api/subscriptions/unsubscribe`.
  - `NotifiedMoviesController`: `GET /api/movies/recent` (public), `GET /api/movies` (paginated/filtered/sortable admin table).
  - `DashboardController`: `GET /api/dashboard`, `GET/PUT /api/config`, `POST /api/config/reset`, `POST /api/config/backfill/rerun`, `POST /api/config/cleanup/run`, `GET/PUT /api/config/min-rating`.
  - `LogsController`: `GET /api/logs/recent`, `GET /api/logs/stream` (SSE with `X-Accel-Buffering: no`, `Cache-Control: no-cache, no-transform`, `Last-Event-ID` resume).
  - `GlobalExceptionHandler`: Maps validation/domain errors to structured `ErrorResponse`.
- **`service/`**:
  - `MoviePollingService`: Polls movies API, deduplicates against `notified_movies`, filters by language & IMDb rating, triggers FCM multicast.
  - `NotificationService`: Dispatches FCM notifications, records `multicast_deliveries`, prunes terminal tokens (`UNREGISTERED`, `SENDER_ID_MISMATCH`).
  - `SubscriptionService`: Idempotent subscribe (handles concurrent unique-constraint races) & unsubscribe.
  - `RuntimeConfigService` + `DynamicSchedulingCoordinator`: Live-editable settings persisted in `app_settings` (polling interval/rating/language/URL, backfill, cleanup retention, log buffer) applied dynamically without container restart.
  - `MovieMetadataBackfillService` & `MovieCleanupService`: Background historical metadata backfill and 30-day retention cleanup.
- **`logging/`**: `InMemoryLogAppender`, `LogAppenderRegistrar`, `LogBufferService`, `LogEntry` (ring buffer + SSE fan-out with heartbeat & max client cap).
- **`model/` & `repository/`**: JPA entities `Subscription`, `NotifiedMovie`, `AppSetting`, `MulticastDelivery` + Spring Data JPA repositories.

### Frontend (`frontend/`)
- **`site/src/jsMain/kotlin/ar/com/martinrevert/movienotifier/web/`**:
  - `api/ApiClient.kt` & `ApiModels.kt`: Fetch + `EventSource` SSE client; resolves API base URL via `<meta name="mn-api-base">` -> localhost fallback (`http://localhost:10000`) -> same-origin (`""`).
  - `pages/Index.kt` (`/`), `pages/Movies.kt` (`/movies`), `pages/Config.kt` (`/config`).
  - `components/AppLayout.kt`, `DashboardWidgets.kt`, `LogConsole.kt`; `theme/Palette.kt`.
- **`nginx/default.conf.template`**:
  - Dynamic DNS `resolver 127.0.0.11 valid=30s ipv6=off;` so backend restarts never cause sticky 502s.
  - Injects `X-Admin-Token "${ADMIN_API_TOKEN}"` server-side on `/api/` and `/api/logs/stream` (token never exposed to browser JS).
  - Disables proxy buffering on `/api/logs/stream` for real-time SSE behind Nginx + Cloudflare.
  - Sets `Cache-Control: public, max-age=0, must-revalidate` on `.js`/`.css` because Kobweb exports unhashed `site.js`.

---

## 6. Build, Test & Local Development Commands

### Backend (Java 25)
```bash
# Run full unit & slice test suite (H2 in-memory + WebMvcTest + DataJpaTest)
./gradlew test

# Run backend locally on port 10000 (auto-imports application-local.properties if present)
./gradlew bootRun

# Native compile (local arch)
./gradlew nativeCompile

# Cross-compile ARM64 native binary + Docker image archive (Docker Buildx)
./build-native.sh aarch64
```

### Frontend (JDK 21 + Kobweb CLI `0.9.23`)
```bash
# Development server with hot reload on port 5000 (or use IDE .run/ configs)
cd frontend/site && kobweb run

# Export static production bundle (frontend/site/.kobweb/site)
cd frontend/site && kobweb export --layout static --notty
```

### IDE Run Configurations (`.run/`)
- `Dev FullStack (Backend + Frontend)` / `Dev Stop (Backend + Frontend)`
- `Frontend Dev (Hot Reload)` / `Frontend Stop`

---

## 7. Agent Verification Checklist Before Finishing a Task

- **Backend changes**: Run `./gradlew test` and ensure all unit, WebMvc, and DataJpa tests pass; verify native-image reflection/AOT compatibility for any new serialized types.
- **Frontend changes**: Verify Kobweb export / Kotlin/JS compilation and confirm `ApiClient` + Nginx routing works on port `5000`.
- **Workflow / Compose changes**: Confirm `master`/`development` stay bot-free, no GitHub Release step exists, port stays `5000`, and `deploy` branch contains only valid Compose files.
- **Portainer changes**: Never use `StackUpdateGit` without `Env` on stacks with secrets; use `StackGitRedeploy`, then verify `StackInspect`, container health/networks via `docker_proxy`, and live HTTP endpoints.
- **Doc changes**: Keep `README.md` / `README.es.md` recruiter-friendly and high-level; keep `TECHNIC.md` / `TECHNIC.es.md` synchronized in both English and Spanish.
