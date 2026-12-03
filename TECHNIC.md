# Movie Notifier — Technical Documentation

🌐 **English** | [Español](TECHNIC.es.md) | [← Back to Overview (README)](README.md)

![Java 25](https://img.shields.io/badge/Java-25-orange?logo=openjdk)
![Spring Boot 4](https://img.shields.io/badge/Spring%20Boot-4.0.4-brightgreen?logo=springboot)
![GraalVM Native](https://img.shields.io/badge/GraalVM-Native%20Image-red?logo=graalvm)
![Kotlin/JS Kobweb](https://img.shields.io/badge/Frontend-Kobweb%20%2F%20Kotlin%20JS-7F52FF?logo=kotlin)
![Docker Multi-Arch](https://img.shields.io/badge/Architecture-AMD64%20%7C%20ARM64-blue?logo=docker)
![Firebase FCM](https://img.shields.io/badge/Firebase-Cloud%20Messaging-yellow?logo=firebase)
![MariaDB](https://img.shields.io/badge/Database-MariaDB-informational?logo=mariadb)

Complete technical reference covering system architecture, service flows, database schema, REST & SSE APIs, frontend reverse proxy, configuration, multi-arch GraalVM native compilation, GitOps CI/CD, and production operations.

---

## Table of Contents

- [Technology Stack](#technology-stack)
- [System Architecture](#system-architecture)
- [Project Layout](#project-layout)
- [Core Service Flows](#core-service-flows)
  - [1. Subscribe (Idempotent)](#1-subscribe-idempotent)
  - [2. Unsubscribe](#2-unsubscribe)
  - [3. Poll, Filter & Deduplicate](#3-poll-filter--deduplicate)
  - [4. Notification Delivery & Self-Healing Tokens](#4-notification-delivery--self-healing-tokens)
  - [5. Background Backfill, Retention Cleanup & Live Config](#5-background-backfill-retention-cleanup--live-config)
- [Database Schema](#database-schema)
- [REST & SSE API Reference](#rest--sse-api-reference)
  - [Public Routes (Mobile & Probes)](#public-routes-mobile--probes)
  - [Protected Administrative Routes](#protected-administrative-routes)
- [Web Dashboard & Nginx Reverse Proxy](#web-dashboard--nginx-reverse-proxy)
- [Configuration Reference](#configuration-reference)
- [Quickstart: Local Development](#quickstart-local-development)
- [Build & Native Cross-Compilation](#build--native-cross-compilation)
- [CI/CD & GitOps Pipeline](#cicd--gitops-pipeline)
- [Production Deployment Options](#production-deployment-options)
- [Troubleshooting & FAQ](#troubleshooting--faq)
- [Security & Best Practices](#security--best-practices)

---

## Technology Stack

| Layer | Technology | Version / Notes |
| :--- | :--- | :--- |
| **Backend Runtime** | Java / GraalVM Community | Java `25`, Spring Boot `4.0.4`, Virtual Threads enabled |
| **Native Compilation** | GraalVM Native Build Tools | `0.11.1`, ARMv8.0 `compatibility` baseline (Raspberry Pi 4 safe) |
| **Persistence** | MariaDB + Spring Data JPA / Hibernate + HikariCP | Low-footprint pool (`max=3`, `min-idle=1`), H2 for tests |
| **Push Notifications** | Firebase Admin SDK | `9.4.3` (`gax-grpc` excluded to trim native binary) |
| **Web Dashboard** | Kotlin/JS + Kobweb + Compose HTML | Kotlin `2.4.10`, Kobweb `0.25.1`, Compose HTML `1.11.1` |
| **Web Gateway** | Nginx Alpine | `nginx:1.27-alpine`, same-origin reverse proxy + unbuffered SSE |
| **CI/CD & Registry** | GitHub Actions + GHCR + Portainer GitOps | Orphan `deploy` branch polling (`5m`), GHCR packages only |

---

## System Architecture

```mermaid
flowchart LR
    Mobile[Mobile Client]
    Admin[Admin Browser]
    CF[Cloudflare Access / LAN]
    Nginx[Nginx Web Container<br/>:5000 -> :80]
    API[Spring Boot Native Backend<br/>:10000]
    Auth[AdminApiAuthFilter]
    SubSvc[SubscriptionService]
    Poller[MoviePollingService]
    DynCfg[RuntimeConfigService &<br/>DynamicSchedulingCoordinator]
    Logs[LogBufferService<br/>Ring Buffer + SSE]
    YTS[Movies API]
    DB[(MariaDB)]
    FCM[Firebase Cloud Messaging]

    Mobile -->|POST /api/subscriptions/*<br/>GET /api/movies/recent| API
    Admin --> CF --> Nginx
    Nginx -->|Static Kobweb site| Admin
    Nginx -->|Same-origin /api/* + X-Admin-Token<br/>& unbuffered SSE /api/logs/stream| Auth --> API

    API --> SubSvc --> DB
    API --> DynCfg --> DB
    API --> Logs
    Poller -->|GET list_movies.json| YTS
    Poller -->|deduplicate & persist| DB
    Poller -->|multicast| FCM --> Mobile
```

---

## Project Layout

```text
├── .github/workflows/
│   ├── release-arm64.yml                  # ARM64 native compile, GHCR push, deploy branch update
│   └── release-web-arm64.yml              # Kobweb static export, multi-arch Nginx GHCR push, deploy update
├── .run/                                  # IntelliJ / Android Studio full-stack & frontend run configs
├── build.gradle                           # Backend build, dependencies, GraalVM native config
├── build-native.sh                        # Local AMD64 & Docker Buildx ARM64 native build script
├── Dockerfile.native                      # Multi-stage GraalVM 25 builder + debian-slim runtime
├── docker-compose.yml                     # Backend Compose template (pinned on `deploy` branch)
├── docker-compose.web.yml                 # Web dashboard Compose template (port 5000, shared network)
├── src/main/java/ar/com/martinrevert/movienotifier/
│   ├── MovieNotifierApplication.java      # Spring Boot entrypoint
│   ├── config/
│   │   ├── AdminApiAuthFilter.java        # Constant-time X-Admin-Token / Bearer filter for admin routes
│   │   ├── CorsConfig.java                # Configurable CORS allowed origins
│   │   ├── DataSourceConfig.java          # MariaDB HikariCP configuration
│   │   ├── FirebaseConfig.java            # Firebase Admin SDK initialization
│   │   ├── NativeHintsConfig.java         # GraalVM AOT reflection & reachability hints
│   │   ├── RestClientConfig.java          # Outbound HTTP client timeouts & logging
│   │   ├── SchedulingConfig.java          # Task scheduler setup
│   │   └── TimeConfig.java                # Injectable UTC Clock bean
│   ├── controller/
│   │   ├── DashboardController.java       # /api/dashboard, /api/config/**
│   │   ├── GlobalExceptionHandler.java    # Structured JSON ErrorResponse handler
│   │   ├── HealthController.java          # Lightweight GET /health probe
│   │   ├── LogsController.java            # GET /api/logs/recent & SSE GET /api/logs/stream
│   │   ├── NotifiedMoviesController.java  # GET /api/movies/recent (public) & GET /api/movies (paged)
│   │   └── SubscriptionController.java    # POST /api/subscriptions/subscribe & unsubscribe
│   ├── dto/                               # Immutable Java records for all API requests/responses
│   ├── logging/                           # Logback InMemoryLogAppender, LogBufferService (SSE fan-out)
│   ├── model/                             # JPA entities & external API DTOs
│   ├── repository/                        # Spring Data JPA repositories
│   └── service/
│       ├── DashboardService.java          # Aggregated operational metrics
│       ├── DynamicSchedulingCoordinator.java # Live rescheduling without restarts
│       ├── MovieCleanupService.java       # Retention-based DB cleanup
│       ├── MovieMetadataBackfillService.java # Historical metadata & status backfill
│       ├── MoviePollingService.java       # Scheduled polling, filtering & deduplication
│       ├── NotificationService.java       # FCM multicast dispatch & self-healing token cleanup
│       ├── NotifiedMoviesService.java     # Recent window & paginated search queries
│       ├── PollingStatusTracker.java      # In-memory last-poll telemetry
│       ├── RuntimeConfigService.java      # Live DB-backed config overrides & validation
│       └── SubscriptionService.java       # Concurrency-safe idempotent subscription management
├── src/main/resources/
│   ├── application.properties             # 12-Factor config with env var defaults
│   ├── application-local.properties.example # Local dev template
│   └── META-INF/native-image/             # GraalVM reachability & reflection metadata
├── src/test/java/...                      # JUnit 5 unit, WebMvcTest, and DataJpaTest (H2) suites
└── frontend/
    ├── Dockerfile                         # Nginx 1.27 Alpine image + `<meta name="mn-api-base">` injection
    ├── nginx/default.conf.template        # Dynamic DNS resolver, API proxy, unbuffered SSE, cache headers
    └── site/src/jsMain/kotlin/.../web/
        ├── AppEntry.kt                    # Kobweb Silk app root & theme setup
        ├── api/                           # ApiClient.kt (same-origin + SSE) & ApiModels.kt
        ├── components/                    # AppLayout, DashboardWidgets, LogConsole
        ├── pages/                         # Index (/), Movies (/movies), Config (/config)
        └── theme/                         # Palette.kt
```

---

## Core Service Flows

### 1. Subscribe (Idempotent)

Handles new registrations and concurrent duplicate registration races gracefully without surfacing unique-constraint errors to clients:

```mermaid
sequenceDiagram
    participant C as Client
    participant Ctrl as SubscriptionController
    participant Svc as SubscriptionService
    participant Repo as SubscriptionRepository
    participant DB as MariaDB

    C->>Ctrl: POST /api/subscriptions/subscribe?token=...
    Ctrl->>Svc: subscribe(token)
    Svc->>Repo: findByRegistrationToken(token)
    Repo->>DB: SELECT by token
    alt token exists
        DB-->>Repo: existing row
        Repo-->>Svc: existing subscription
    else token does not exist
        DB-->>Repo: empty
        Svc->>Repo: save(subscription)
        Repo->>DB: INSERT
        alt concurrent insert race
            DB-->>Repo: unique constraint error
            Svc->>Repo: findByRegistrationToken(token)
            Repo->>DB: SELECT by token
            Repo-->>Svc: existing subscription
        else insert success
            Repo-->>Svc: saved subscription
        end
    end
    Svc-->>Ctrl: subscription
    Ctrl-->>C: 200 OK + SubscriptionResponse JSON
```

### 2. Unsubscribe

Removes a device token if present; no-op when already absent:

```mermaid
sequenceDiagram
    participant C as Client
    participant Ctrl as SubscriptionController
    participant Svc as SubscriptionService
    participant Repo as SubscriptionRepository
    participant DB as MariaDB

    C->>Ctrl: POST /api/subscriptions/unsubscribe?token=...
    Ctrl->>Svc: unsubscribe(token)
    Svc->>Repo: findByRegistrationToken(token)
    Repo->>DB: SELECT by token
    alt exists
        Repo->>DB: DELETE
    else not found
        Svc->>Svc: no-op
    end
    Ctrl-->>C: 204 No Content
```

### 3. Poll, Filter & Deduplicate

Retrieves latest releases from the movies API, checks each movie ID against `notified_movies`, persists both notified and skipped records (so movies are never re-evaluated), and triggers push alerts only for unseen titles matching language and minimum IMDb rating:

```mermaid
sequenceDiagram
    participant Sch as DynamicSchedulingCoordinator
    participant Poll as MoviePollingService
    participant API as Movies API
    participant Repo as NotifiedMovieRepository
    participant DB as MariaDB
    participant Notif as NotificationService

    Sch->>Poll: pollMovies()
    Poll->>API: GET /api/v2/list_movies.json
    API-->>Poll: MovieResponse
    loop each movie
        Poll->>Repo: existsById(movieId)
        Repo->>DB: SELECT by movieId
        alt already processed
            Poll->>Poll: skip
        else new movie
            Poll->>Repo: saveAndFlush(movie + status + metadata)
            Repo->>DB: INSERT notified_movies
            opt matches language & minRating
                Poll->>Notif: sendMovieNotification(movie)
            end
        end
    end
```

### 4. Notification Delivery & Self-Healing Tokens

Dispatches push messages to all registered tokens, records a `MulticastDelivery` audit row, and automatically removes tokens returning terminal FCM errors (`UNREGISTERED`, `SENDER_ID_MISMATCH`):

```mermaid
sequenceDiagram
    participant Notif as NotificationService
    participant SubSvc as SubscriptionService
    participant FCM as FirebaseMessaging
    participant DB as MariaDB

    Notif->>SubSvc: getAllSubscriptions()
    SubSvc->>DB: SELECT subscriptions
    DB-->>Notif: token list

    loop each token
        Notif->>FCM: send(Message)
        alt success
            FCM-->>Notif: messageId
        else terminal token error
            FCM-->>Notif: UNREGISTERED / SENDER_ID_MISMATCH
            Notif->>SubSvc: unsubscribe(token)
            SubSvc->>DB: DELETE subscription
        else transient error
            FCM-->>Notif: exception
            Notif->>Notif: log & continue
        end
    end
    Notif->>DB: INSERT multicast_deliveries summary
```

### 5. Background Backfill, Retention Cleanup & Live Config

- **Metadata Backfill (`MovieMetadataBackfillService`)**: Periodically enriches legacy movie rows missing metadata (poster, IMDb rating, year, language, status) in small batches (`movie.backfill.batch-size`) and automatically stops once complete; can be re-triggered on demand via `POST /api/config/backfill/rerun`.
- **Retention Cleanup (`MovieCleanupService`)**: Deletes expired movie records older than `movie.cleanup.retention-days` (default `30` days) on a daily schedule or on demand via `POST /api/config/cleanup/run`.
- **Live Runtime Config (`RuntimeConfigService` + `DynamicSchedulingCoordinator`)**: Stores overrides in `app_settings` and dynamically reschedules polling, backfill, and cleanup tasks without restarting the container.

---

## Database Schema

Hibernate (`spring.jpa.hibernate.ddl-auto=update`) manages four MariaDB tables:

| Table | Entity | Purpose |
| :--- | :--- | :--- |
| `subscriptions` | `Subscription` | Registered FCM device tokens (`registration_token` unique) and subscription timestamps. |
| `notified_movies` | `NotifiedMovie` | Deduplication ledger storing `movie_id`, title, IMDb rating, language, year, poster/URL metadata, status (`NOTIFIED` / `SKIPPED`), and timestamps. |
| `app_settings` | `AppSetting` | Key-value runtime configuration overrides (`setting_key`, `setting_value`, `updated_at`) applied dynamically over `application.properties` defaults. |
| `multicast_deliveries` | `MulticastDelivery` | Historical telemetry for FCM multicast broadcasts (movie title, total recipients, success/failure counts, pruned tokens, timestamp). |

---

## REST & SSE API Reference

### Public Routes (Mobile & Probes)

Accessible without `X-Admin-Token` even when `APP_ADMIN_TOKEN` is configured:

| Method | Path | Description |
| :--- | :--- | :--- |
| `GET` | `/health` | Lightweight liveness probe returning `200 OK` with `{"status":"UP"}`. |
| `POST` | `/api/subscriptions/subscribe?token=<FCM_TOKEN>` | Idempotently registers a device token. Returns `200 OK` + `SubscriptionResponse`. Blank/missing token returns `400`. |
| `POST` | `/api/subscriptions/unsubscribe?token=<FCM_TOKEN>` | Removes a device token (no-op if absent). Returns `204 No Content`. |
| `GET` | `/api/movies/recent` | Returns JSON array of movies notified within the recent window (default `15` days), newest first. |

### Protected Administrative Routes

Protected by `AdminApiAuthFilter` (constant-time comparison against `APP_ADMIN_TOKEN` via `X-Admin-Token: <token>` or `Authorization: Bearer <token>` when configured; Nginx injects `X-Admin-Token` automatically from `ADMIN_API_TOKEN`):

| Method | Path | Description |
| :--- | :--- | :--- |
| `GET` | `/api/dashboard` | Operational summary: service status, `version`, uptime, subscriber/movie counts, active rating config, polling telemetry, and last multicast stats. |
| `GET` | `/api/movies` | Paginated, filterable, sortable movie table (`page`, `size`, `status=ALL\|NOTIFIED\|SKIPPED`, `q`, `sortBy`, `sortDir`). |
| `GET` | `/api/config` | Returns full live configuration, source (`DEFAULT` vs `DATABASE`), live backfill/cleanup state, and read-only startup parameters. |
| `PUT` | `/api/config` | Atomically validates, persists to `app_settings`, and applies one or more runtime settings (including rescheduling). |
| `POST` | `/api/config/reset` | Clears all persisted `app_settings` overrides and restores startup defaults. |
| `POST` | `/api/config/backfill/rerun` | Resets backfill state and triggers an immediate scan. |
| `POST` | `/api/config/cleanup/run` | Executes retention cleanup immediately on demand. |
| `GET` / `PUT` | `/api/config/min-rating` | Reads or updates the minimum IMDb rating threshold (`0.0`–`10.0`). |
| `GET` | `/api/logs/recent?limit=200` | Returns recent log lines from the in-memory ring buffer (`Cache-Control: no-store`). |
| `GET` | `/api/logs/stream` | Server-Sent Events (`text/event-stream`) live rotating log stream with `Last-Event-ID` resume and periodic heartbeats. |

---

## Web Dashboard & Nginx Reverse Proxy

The web dashboard lives under `frontend/` and is deployed as a separate container (`movie-notifier-web`) exposing host port **`5000`** (`:80` inside Nginx):

- **Pages**:
  - `/` (`Index.kt`): Operational KPIs, polling health, last multicast stats, and live streaming log console (`LogConsole.kt`).
  - `/movies` (`Movies.kt`): Searchable, paginated, sortable movie history table with status filtering.
  - `/config` (`Config.kt`): Live runtime configuration editor, reset to defaults, and manual backfill/cleanup triggers.
- **API Base Resolution (`ApiClient.kt`)**:
  1. Checks `<meta name="mn-api-base" content="...">` in HTML `<head>`. `frontend/Dockerfile` injects `<meta name="mn-api-base" content="">` into all exported HTML files so production builds always use same-origin relative URLs (even when accessed at `http://localhost:5000`).
  2. Falls back to `http://localhost:10000` only during local `kobweb run` development (when no meta tag is present on `localhost`/`127.0.0.1`).
  3. Uses same-origin (`""`) on any remote hostname/domain.
- **Nginx Gateway (`frontend/nginx/default.conf.template`)**:
  - Uses Docker's embedded DNS `resolver 127.0.0.11 valid=30s ipv6=off;` with a variable `$backend_upstream` so backend container recreations never cause stale IP 502 errors.
  - Proxies `/api/` and `/health` to `${BACKEND_UPSTREAM}` (default `http://movie-notifier:10000` over the external Docker network `movie-notifier-stack_default`), injecting `X-Admin-Token` server-side.
  - Disables proxy buffering (`proxy_buffering off`, `X-Accel-Buffering: no`, `Cache-Control: no-cache, no-transform`) on `/api/logs/stream` for real-time SSE through Nginx and Cloudflare.
  - Forces revalidation (`Cache-Control: public, max-age=0, must-revalidate`) on `.js`/`.css` since Kobweb exports unhashed `site.js`.
  - Exposes `/web-health` for independent container health checks.

---

## Configuration Reference

### Backend (`src/main/resources/application.properties`)

| Environment Variable | Property Key | Default | Description |
| :--- | :--- | :--- | :--- |
| `SERVER_PORT` | `server.port` | `10000` | Backend HTTP port |
| `APP_VERSION` | `app.version` | `dev` | Reported in `/api/dashboard` (set by Docker image build) |
| `APP_ADMIN_TOKEN` | `app.admin.token` | *(empty)* | Optional shared secret protecting admin routes |
| `APP_CORS_ALLOWED_ORIGINS` | `app.cors.allowed-origins` | `http://localhost:5000,http://127.0.0.1:5000` | Comma-separated CORS origins for local dev |
| `FIREBASE_SERVICE_ACCOUNT_FILE` | `firebase.service-account-file` | `${GOOGLE_APPLICATION_CREDENTIALS:serviceAccountKey.json}` | Path to Firebase service account JSON |
| `SPRING_DATASOURCE_DRIVER_CLASS_NAME` | `spring.datasource.driver-class-name` | `org.mariadb.jdbc.Driver` | JDBC driver class |
| `SPRING_DATASOURCE_URL` | `spring.datasource.url` | *(required)* | Full MariaDB JDBC URL |
| `SPRING_DATASOURCE_USERNAME` | `spring.datasource.username` | *(required)* | Database username |
| `SPRING_DATASOURCE_PASSWORD` | `spring.datasource.password` | *(required)* | Database password |
| `HIKARI_MAX_POOL_SIZE` / `HIKARI_MIN_IDLE` | `spring.datasource.hikari.*` | `3` / `1` | Low-footprint HikariCP pool sizing |
| `JPA_DDL_AUTO` | `spring.jpa.hibernate.ddl-auto` | `update` | Hibernate schema strategy (never `create*` in prod) |
| `MOVIE_POLLING_ENABLED` | `movie.polling.enabled` | `true` | Enable/disable movie polling |
| `MOVIE_POLLING_DELAY_MS` | `movie.polling.fixed-delay-ms` | `60000` | Polling delay in milliseconds |
| `MOVIE_MIN_RATING` | `movie.polling.min-rating` | `6.5` | Minimum IMDb rating threshold |
| `MOVIE_REQUIRED_LANGUAGE` | `movie.polling.required-language` | `en` | Required ISO language code |
| `MOVIE_API_BASE_URL` | `movie.api.base-url` | `https://movies-api.accel.li/api/v2/` | Movies API base URL (trailing slash required) |
| `MOVIE_API_CONNECT_TIMEOUT_MS` / `READ_TIMEOUT_MS` | `movie.api.*-timeout-ms` | `10000` / `15000` | Outbound HTTP client timeouts |
| `MOVIE_RECENT_DAYS_WINDOW` | `movie.recent.days-window` | `15` | Look-back days for `/api/movies/recent` |
| `MOVIE_BACKFILL_ENABLED` / `BATCH_SIZE` / `INITIAL_DELAY_MS` / `FIXED_DELAY_MS` | `movie.backfill.*` | `true` / `15` / `5000` / `30000` | Background metadata backfill tuning |
| `MOVIE_CLEANUP_ENABLED` / `RETENTION_DAYS` / `INITIAL_DELAY_MS` / `INTERVAL_MS` | `movie.cleanup.*` | `true` / `30` / `60000` / `86400000` | Expired movie retention cleanup |
| `MOVIE_LOGS_BUFFER_SIZE` / `MAX_SSE_CLIENTS` / `SSE_HEARTBEAT_MS` | `movie.logs.*` | `400` / `10` / `20000` | In-memory ring buffer & SSE limits |
| `TASK_SCHEDULING_POOL_SIZE` | `spring.task.scheduling.pool.size` | `4` | Spring task scheduler thread pool size |

### Web Dashboard (`docker-compose.web.yml` / `frontend/Dockerfile`)

| Environment Variable | Default | Description |
| :--- | :--- | :--- |
| `WEB_PORT` | `5000` | Host port mapped to container port `80` |
| `BACKEND_UPSTREAM` | `http://movie-notifier:10000` | Backend base URL reachable from Nginx (no trailing slash) |
| `BACKEND_NETWORK` | `movie-notifier-stack_default` | External Docker network shared with backend stack |
| `ADMIN_API_TOKEN` | *(empty)* | Injected by Nginx as `X-Admin-Token` header on `/api/` requests |

---

## Quickstart: Local Development

### 1. Provide Firebase Credentials
1. In [Firebase Console](https://console.firebase.google.com/) > **Project settings** > **Service accounts**, generate a new Java Admin SDK private key.
2. Save it at `./serviceAccountKey.json` (git-ignored).

### 2. Configure Local Database
```bash
cp src/main/resources/application-local.properties.example src/main/resources/application-local.properties
```
Edit `src/main/resources/application-local.properties` with your local MariaDB credentials. (`application.properties` automatically imports it via `spring.config.import=optional:classpath:application-local.properties`).

### 3. Run Backend & Frontend
- **Backend (Java 25, port `10000`)**:
  ```bash
  ./gradlew test
  ./gradlew bootRun
  ```
- **Frontend (JDK 21 + Kobweb CLI `0.9.23`, port `5000`)**:
  ```bash
  cd frontend/site
  kobweb run
  ```
- Alternatively, launch the preconfigured IDE run configuration **Dev FullStack (Backend + Frontend)** from `.run/`.

---

## Build & Native Cross-Compilation

### JVM Mode
```bash
./gradlew clean test
./gradlew bootRun
```

### Native AMD64 Build (Local GraalVM 25)
```bash
./build-native.sh
./build/native/nativeCompile/movie-notifier-native
```

### Native ARM64 Multi-Arch Build (Docker Buildx)
Cross-compiles an ARM64 native binary and packages an ARM64 container image archive without requiring local ARM hardware:
```bash
./build-native.sh aarch64
docker load -i build/native/docker/movie-notifier-native-latest-arm64.tar
```

Supported `./build-native.sh` options:

| Variable | Default | Description |
| :--- | :--- | :--- |
| `IMAGE_REPO` | `movie-notifier-native` | Docker image repository name |
| `IMAGE_TAG` | `latest` | Docker image tag |
| `IMAGE_TAR_PATH` | `build/native/docker/...` | Output path for exported `.tar` archive |
| `ARM64_MARCH` | `compatibility` | ARM64 CPU baseline (`compatibility` avoids ARMv8.1 LSE instructions for Raspberry Pi 4) |
| `ARM64_NO_CACHE` | `false` | Force clean Docker build (`--no-cache`) |

### Frontend Static Export & Docker Image
```bash
cd frontend/site
kobweb export --layout static --notty
cd ..
docker build -t movie-notifier-web:local .
```

---

## CI/CD & GitOps Pipeline

This repository uses a **bot-free `master` + orphan `deploy` branch** GitOps workflow so `development` and `master` never diverge after releases:

```text
development ──► master (human commits only)
                   │
                   ├──► .github/workflows/release-arm64.yml (ubuntu-24.04-arm)
                   │      • Runs ./gradlew test & nativeCompile (ARM64 compatibility)
                   │      • Computes SemVer from v*.*.* Git tags + Conventional Commits
                   │      • Pushes ghcr.io/martinrevert/movie-notifier:<semver> & :latest
                   │      • Updates docker-compose.yml on orphan branch `deploy`
                   │      • Pushes Git tag v<semver> (no GitHub Release created)
                   │
                   └──► .github/workflows/release-web-arm64.yml (ubuntu-latest)
                          • Exports static Kobweb site
                          • Builds multi-arch (arm64/amd64) Nginx image
                          • Pushes ghcr.io/martinrevert/movie-notifier-web:<short-sha> & :latest
                          • Updates docker-compose.web.yml on orphan branch `deploy`
                   │
                   ▼
          Portainer GitOps (polls `refs/heads/deploy` every 5m)
            • Stack `movie-notifier-stack` -> docker-compose.yml
            • Stack `movie-notifier-web`   -> docker-compose.web.yml (port 5000)
```

---

## Production Deployment Options

### 1. Portainer GitOps (Recommended)
Deploy both stacks from `refs/heads/deploy` with auto-update polling enabled (`ForcePullImage: true`):
1. **`movie-notifier-stack`** (`docker-compose.yml`):
   - Pre-create external Docker volume `firebase_secret_vol` containing `serviceAccountKey.json`.
   - Set environment variables: `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD`, and optionally `APP_ADMIN_TOKEN`.
2. **`movie-notifier-web`** (`docker-compose.web.yml`):
   - Set environment variables: `WEB_PORT=5000`, `BACKEND_UPSTREAM=http://movie-notifier:10000`, `BACKEND_NETWORK=movie-notifier-stack_default`, and optionally `ADMIN_API_TOKEN` (matching `APP_ADMIN_TOKEN`).

### 2. Docker Compose (Manual)
Run the backend and web compose files on the same host (ensuring `firebase_secret_vol` exists and the web stack attaches to the backend's Docker network):
```bash
docker compose -f docker-compose.yml up -d
docker compose -f docker-compose.web.yml up -d
```

### 3. Docker CLI
```bash
docker run -d \
  --name movie-notifier \
  --restart unless-stopped \
  -p 127.0.0.1:10000:10000 \
  -e SERVER_PORT=10000 \
  -e SPRING_DATASOURCE_URL="jdbc:mariadb://db-host:3306/subscriptions?createDatabaseIfNotExist=true&useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC" \
  -e SPRING_DATASOURCE_USERNAME="your_db_user" \
  -e SPRING_DATASOURCE_PASSWORD="your_db_password" \
  -e FIREBASE_SERVICE_ACCOUNT_FILE="/run/secrets/serviceAccountKey.json" \
  -v /path/to/serviceAccountKey.json:/run/secrets/serviceAccountKey.json:ro \
  ghcr.io/martinrevert/movie-notifier:latest
```

### 4. Bare-Metal / Linux VM (Systemd)
Place the native binary at `/opt/movie-notifier/movie-notifier-native`, restrict `serviceAccountKey.json` with `chmod 600`, and create `/etc/systemd/system/movie-notifier.service`:
```ini
[Unit]
Description=Movie Notifier Native Service
After=network.target

[Service]
Type=simple
User=movie-notifier
WorkingDirectory=/opt/movie-notifier
ExecStart=/opt/movie-notifier/movie-notifier-native
Environment=SERVER_PORT=10000
Environment=SPRING_DATASOURCE_URL=jdbc:mariadb://db-host:3306/subscriptions?createDatabaseIfNotExist=true&useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC
Environment=SPRING_DATASOURCE_USERNAME=your_db_user
Environment=SPRING_DATASOURCE_PASSWORD=your_db_password
Environment=FIREBASE_SERVICE_ACCOUNT_FILE=/opt/movie-notifier/serviceAccountKey.json
Restart=always
RestartSec=10

[Install]
WantedBy=multi-user.target
```
Enable with `sudo systemctl daemon-reload && sudo systemctl enable --now movie-notifier`.

---

## Troubleshooting & FAQ

- **Raspberry Pi 4 exits with `required CPU features ... [FP, ASIMD, CRC32, LSE]`**: Recompile with `ARM64_MARCH=compatibility ./build-native.sh aarch64 --no-cache` so GraalVM targets ARMv8.0 (Cortex-A72).
- **`Firebase service account file not found`**: Confirm `serviceAccountKey.json` exists in the project root locally, or inside the mounted `firebase_secret_vol` volume at `/run/secrets/serviceAccountKey.json` in Docker.
- **Dashboard returns `502 Bad Gateway` on `/api/*`**: Verify both `movie-notifier` and `movie-notifier-web` share the same Docker network (`movie-notifier-stack_default`) and `BACKEND_UPSTREAM` matches `http://movie-notifier:10000`.
- **Live log stream (`/api/logs/stream`) buffers or stalls**: Ensure upstream reverse proxies (Cloudflare / Nginx) do not buffer SSE responses; `default.conf.template` already sets `proxy_buffering off` and `X-Accel-Buffering: no`.
- **Duplicate notifications after restart**: Confirm MariaDB storage is persistent and `spring.jpa.hibernate.ddl-auto` is `update` (never `create` or `create-drop`).
- **FCM token errors**: Verify mobile clients belong to the same Firebase project as `serviceAccountKey.json`. Terminal errors (`UNREGISTERED`, `SENDER_ID_MISMATCH`) are automatically pruned.

---

## Security & Best Practices

- **Never Commit Secrets**: Keep `serviceAccountKey.json` and `application-local.properties` out of Git and Docker build contexts.
- **Read-Only Secret Mounts**: Always mount Firebase credentials as `:ro`.
- **Defense in Depth for Admin APIs**: Pair Cloudflare Access (or LAN-only exposure on port `5000`) with `APP_ADMIN_TOKEN` / `ADMIN_API_TOKEN` so admin mutations and live logs require constant-time token verification without exposing secrets to browser JS.
- **Bind Backend to Loopback**: `docker-compose.yml` binds `127.0.0.1:10000:10000` on the host while exposing port `10000` internally over the shared Docker network.
- **Least-Privilege DB User**: Restrict the MariaDB user exclusively to the `subscriptions` schema.
