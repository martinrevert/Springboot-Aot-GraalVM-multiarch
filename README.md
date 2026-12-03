# Movie Notifier

🌐 **English** | [Español](README.es.md)

> **Automated movie release discovery, real-time mobile push notifications, and a live operations web dashboard — compiled to native machine code for ultra-lightweight edge servers.**

Movie Notifier monitors new movie releases around the clock, automatically filters out low-rated titles, and sends instant push notifications to subscribed mobile devices via Firebase Cloud Messaging (FCM). It also includes a real-time web control panel to track delivery history, inspect live server logs, and tune rules on the fly without restarting the service.

---

## What It Does

- **Smart Movie Discovery**: Continuously checks for new releases and only alerts users when a movie matches configured quality and language criteria (such as IMDb rating thresholds).
- **Instant Push Notifications**: Delivers real-time notifications to mobile devices through Firebase Cloud Messaging without ever sending duplicate alerts — even across restarts.
- **Self-Healing Subscriptions**: Automatically detects and cleans up expired, uninstalled, or invalid device tokens to keep delivery fast and reliable.
- **Live Operations Dashboard**: A modern web interface that lets operators monitor system health, browse and filter the complete movie history, stream live server logs in real time, and update filters or schedules instantaneously with zero downtime.
- **Edge-Ready Efficiency**: Compiled ahead-of-time into a standalone native executable, achieving sub-second startup and a tiny memory footprint capable of running comfortably on low-power ARM64 hardware like a Raspberry Pi 4.

---

## High-Level Architecture

```mermaid
flowchart LR
    Feed[Movie Releases Feed] --> Backend[Movie Notifier Engine<br/>Native ARM64 / AMD64]
    Backend <--> DB[(MariaDB<br/>History & Settings)]
    Backend --> FCM[Firebase Cloud Messaging]
    FCM --> Mobile[Subscribed Mobile Devices]
    Operator[Operator / Admin] --> Web[Live Web Dashboard<br/>Real-Time Logs & Controls]
    Web <--> Backend
```

---

## Engineering Highlights

| Area | Highlight |
| :--- | :--- |
| **Backend Performance** | Built with **Java 25**, **Spring Boot**, and **GraalVM Native Image (AOT)** with Virtual Threads for near-instant startup and low RAM consumption. |
| **Full-Stack Web UI** | Reactive static web dashboard built in **Kotlin/JS (Kobweb & Compose HTML)** behind a reverse-proxy **Nginx** gateway with real-time Server-Sent Events (SSE) log streaming. |
| **Resilience & Data Integrity** | Concurrency-safe idempotent subscriptions, persistent deduplication, automated background metadata backfill, and scheduled retention cleanup. |
| **Dynamic Live Configuration** | Operational parameters (rating thresholds, polling cadence, retention windows) can be adjusted live from the dashboard and persisted without redeploying. |
| **Automated Multi-Arch CI/CD & GitOps** | Automated testing, native ARM64 & multi-arch container builds published to GitHub Container Registry (GHCR), and hands-free GitOps deployments via Portainer. |

---

## Documentation

- **Technical Documentation (Architecture, API, Setup & Deployment)**:
  - [TECHNIC.md](TECHNIC.md) (English)
  - [TECHNIC.es.md](TECHNIC.es.md) (Español)
- **AI Agent Guidelines & Operational Rules**:
  - [AGENTS.md](AGENTS.md)
