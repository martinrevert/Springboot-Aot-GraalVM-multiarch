# Movie Notifier — Documentación Técnica

🌐 [English](TECHNIC.md) | **Español** | [← Volver al Resumen (README)](README.es.md)

![Java 25](https://img.shields.io/badge/Java-25-orange?logo=openjdk)
![Spring Boot 4](https://img.shields.io/badge/Spring%20Boot-4.0.4-brightgreen?logo=springboot)
![GraalVM Native](https://img.shields.io/badge/GraalVM-Native%20Image-red?logo=graalvm)
![Kotlin/JS Kobweb](https://img.shields.io/badge/Frontend-Kobweb%20%2F%20Kotlin%20JS-7F52FF?logo=kotlin)
![Docker Multi-Arch](https://img.shields.io/badge/Architecture-AMD64%20%7C%20ARM64-blue?logo=docker)
![Firebase FCM](https://img.shields.io/badge/Firebase-Cloud%20Messaging-yellow?logo=firebase)
![MariaDB](https://img.shields.io/badge/Database-MariaDB-informational?logo=mariadb)

Referencia técnica completa que cubre arquitectura del sistema, flujos de servicios, esquema de base de datos, API REST y SSE, reverse proxy del frontend, configuración, compilación nativa multi-arquitectura con GraalVM, pipeline CI/CD GitOps y operación en producción.

---

## Tabla de Contenidos

- [Stack Tecnológico](#stack-tecnológico)
- [Arquitectura del Sistema](#arquitectura-del-sistema)
- [Estructura del Proyecto](#estructura-del-proyecto)
- [Flujos Principales de Servicio](#flujos-principales-de-servicio)
  - [1. Suscripción (Idempotente)](#1-suscripción-idempotente)
  - [2. Baja de Suscripción](#2-baja-de-suscripción)
  - [3. Polling, Filtrado y Deduplicación](#3-polling-filtrado-y-deduplicación)
  - [4. Envío de Notificaciones y Depuración de Tokens](#4-envío-de-notificaciones-y-depuración-de-tokens)
  - [5. Backfill, Limpieza por Retención y Configuración en Vivo](#5-backfill-limpieza-por-retención-y-configuración-en-vivo)
- [Esquema de Base de Datos](#esquema-de-base-de-datos)
- [Referencia de API REST y SSE](#referencia-de-api-rest-y-sse)
  - [Rutas Públicas (Móvil y Healthchecks)](#rutas-públicas-móvil-y-healthchecks)
  - [Rutas Administrativas Protegidas](#rutas-administrativas-protegidas)
- [Dashboard Web y Reverse Proxy Nginx](#dashboard-web-y-reverse-proxy-nginx)
- [Referencia de Configuración](#referencia-de-configuración)
- [Inicio Rápido: Desarrollo Local](#inicio-rápido-desarrollo-local)
- [Compilación y Cross-Compilación Nativa](#compilación-y-cross-compilación-nativa)
- [Pipeline CI/CD y GitOps](#pipeline-cicd-y-gitops)
- [Opciones de Despliegue en Producción](#opciones-de-despliegue-en-producción)
- [Resolución de Problemas y FAQ](#resolución-de-problemas-y-faq)
- [Seguridad y Buenas Prácticas](#seguridad-y-buenas-prácticas)

---

## Stack Tecnológico

| Capa | Tecnología | Versión / Notas |
| :--- | :--- | :--- |
| **Runtime Backend** | Java / GraalVM Community | Java `25`, Spring Boot `4.0.4`, Virtual Threads habilitados |
| **Compilación Nativa** | GraalVM Native Build Tools | `0.11.1`, baseline ARMv8.0 `compatibility` (compatible con Raspberry Pi 4) |
| **Persistencia** | MariaDB + Spring Data JPA / Hibernate + HikariCP | Pool liviano (`max=3`, `min-idle=1`), H2 en tests |
| **Notificaciones Push** | Firebase Admin SDK | `9.4.3` (`gax-grpc` excluido para reducir el binario nativo) |
| **Dashboard Web** | Kotlin/JS + Kobweb + Compose HTML | Kotlin `2.4.10`, Kobweb `0.25.1`, Compose HTML `1.11.1` |
| **Gateway Web** | Nginx Alpine | `nginx:1.27-alpine`, reverse proxy same-origin + SSE sin buffering |
| **CI/CD y Registry** | GitHub Actions + GHCR + Portainer GitOps | Rama huérfana `deploy` con polling (`5m`), solo packages GHCR |

---

## Arquitectura del Sistema

```mermaid
flowchart LR
    Mobile[Cliente Móvil]
    Admin[Navegador Admin]
    CF[Cloudflare Access / LAN]
    Nginx[Contenedor Web Nginx<br/>:5000 -> :80]
    API[Backend Nativo Spring Boot<br/>:10000]
    Auth[AdminApiAuthFilter]
    SubSvc[SubscriptionService]
    Poller[MoviePollingService]
    DynCfg[RuntimeConfigService y<br/>DynamicSchedulingCoordinator]
    Logs[LogBufferService<br/>Ring Buffer + SSE]
    YTS[API de Películas]
    DB[(MariaDB)]
    FCM[Firebase Cloud Messaging]

    Mobile -->|POST /api/subscriptions/*<br/>GET /api/movies/recent| API
    Admin --> CF --> Nginx
    Nginx -->|Sitio estático Kobweb| Admin
    Nginx -->|Same-origin /api/* + X-Admin-Token<br/>y SSE sin buffer /api/logs/stream| Auth --> API

    API --> SubSvc --> DB
    API --> DynCfg --> DB
    API --> Logs
    Poller -->|GET list_movies.json| YTS
    Poller -->|deduplicar y persistir| DB
    Poller -->|multicast| FCM --> Mobile
```

---

## Estructura del Proyecto

```text
├── .github/workflows/
│   ├── release-arm64.yml                  # Compilación nativa ARM64, push GHCR, actualización rama deploy
│   └── release-web-arm64.yml              # Export estático Kobweb, imagen Nginx multi-arch GHCR, actualización deploy
├── .run/                                  # Run configurations de IntelliJ / Android Studio (FullStack y Frontend)
├── build.gradle                           # Build backend, dependencias y configuración GraalVM Native
├── build-native.sh                        # Script de compilación nativa AMD64 local y ARM64 vía Docker Buildx
├── Dockerfile.native                      # Builder multi-stage GraalVM 25 + runtime debian-slim
├── docker-compose.yml                     # Plantilla Compose del backend (tag inmutable en rama `deploy`)
├── docker-compose.web.yml                 # Plantilla Compose del dashboard web (puerto 5000, red compartida)
├── src/main/java/ar/com/martinrevert/movienotifier/
│   ├── MovieNotifierApplication.java      # Punto de entrada Spring Boot
│   ├── config/
│   │   ├── AdminApiAuthFilter.java        # Filtro de token constante (X-Admin-Token / Bearer) para rutas admin
│   │   ├── CorsConfig.java                # Orígenes CORS configurables
│   │   ├── DataSourceConfig.java          # Configuración de HikariCP para MariaDB
│   │   ├── FirebaseConfig.java            # Inicialización de Firebase Admin SDK
│   │   ├── NativeHintsConfig.java         # Hints de reflexión y reachability para GraalVM AOT
│   │   ├── RestClientConfig.java          # Timeouts y logging del cliente HTTP saliente
│   │   ├── SchedulingConfig.java          # Configuración del scheduler de tareas
│   │   └── TimeConfig.java                # Bean Clock UTC inyectable
│   ├── controller/
│   │   ├── DashboardController.java       # /api/dashboard, /api/config/**
│   │   ├── GlobalExceptionHandler.java    # Manejo centralizado de errores con ErrorResponse JSON
│   │   ├── HealthController.java          # Endpoint liviano GET /health
│   │   ├── LogsController.java            # GET /api/logs/recent y SSE GET /api/logs/stream
│   │   ├── NotifiedMoviesController.java  # GET /api/movies/recent (público) y GET /api/movies (paginado)
│   │   └── SubscriptionController.java    # POST /api/subscriptions/subscribe y unsubscribe
│   ├── dto/                               # Records Java inmutables para requests y responses
│   ├── logging/                           # InMemoryLogAppender Logback, LogBufferService (fan-out SSE)
│   ├── model/                             # Entidades JPA y modelos de respuesta externa
│   ├── repository/                        # Repositorios Spring Data JPA
│   └── service/
│       ├── DashboardService.java          # Métricas operativas agregadas
│       ├── DynamicSchedulingCoordinator.java # Reprogramación dinámica sin reinicio
│       ├── MovieCleanupService.java       # Limpieza programada por retención
│       ├── MovieMetadataBackfillService.java # Completado de metadatos y estados históricos
│       ├── MoviePollingService.java       # Polling programado, filtrado y deduplicación
│       ├── NotificationService.java       # Envío multicast FCM y depuración automática de tokens
│       ├── NotifiedMoviesService.java     # Consultas recientes y tabla paginada con búsqueda
│       ├── PollingStatusTracker.java      # Telemetría en memoria del último ciclo de polling
│       ├── RuntimeConfigService.java      # Overrides de configuración en BD y validación atómica
│       └── SubscriptionService.java       # Gestión idempotente de suscripciones segura ante concurrencia
├── src/main/resources/
│   ├── application.properties             # Configuración 12-Factor con variables de entorno
│   ├── application-local.properties.example # Plantilla para desarrollo local
│   └── META-INF/native-image/             # Metadatos de reflexión y reachability para GraalVM
├── src/test/java/...                      # Tests unitarios JUnit 5, WebMvcTest y DataJpaTest (H2)
└── frontend/
    ├── Dockerfile                         # Imagen Nginx 1.27 Alpine + inyección `<meta name="mn-api-base">`
    ├── nginx/default.conf.template        # Resolver DNS dinámico, proxy API, SSE sin buffer, headers de caché
    └── site/src/jsMain/kotlin/.../web/
        ├── AppEntry.kt                    # Raíz de la app Kobweb Silk y tema
        ├── api/                           # ApiClient.kt (same-origin + SSE) y ApiModels.kt
        ├── components/                    # AppLayout, DashboardWidgets, LogConsole
        ├── pages/                         # Index (/), Movies (/movies), Config (/config)
        └── theme/                         # Palette.kt
```

---

## Flujos Principales de Servicio

### 1. Suscripción (Idempotente)

Maneja registros nuevos y condiciones de carrera concurrentes sin devolver errores de clave única a los clientes:

```mermaid
sequenceDiagram
    participant C as Cliente
    participant Ctrl as SubscriptionController
    participant Svc as SubscriptionService
    participant Repo as SubscriptionRepository
    participant DB as MariaDB

    C->>Ctrl: POST /api/subscriptions/subscribe?token=...
    Ctrl->>Svc: subscribe(token)
    Svc->>Repo: findByRegistrationToken(token)
    Repo->>DB: SELECT por token
    alt el token ya existe
        DB-->>Repo: fila existente
        Repo-->>Svc: suscripción existente
    else el token no existe
        DB-->>Repo: vacío
        Svc->>Repo: save(subscription)
        Repo->>DB: INSERT
        alt race condition de inserción concurrente
            DB-->>Repo: error de unique constraint
            Svc->>Repo: findByRegistrationToken(token)
            Repo->>DB: SELECT por token
            Repo-->>Svc: suscripción existente
        else inserción exitosa
            Repo-->>Svc: suscripción guardada
        end
    end
    Svc-->>Ctrl: suscripción
    Ctrl-->>C: 200 OK + SubscriptionResponse JSON
```

### 2. Baja de Suscripción

Elimina el token si existe; no-op si ya fue removido:

```mermaid
sequenceDiagram
    participant C as Cliente
    participant Ctrl as SubscriptionController
    participant Svc as SubscriptionService
    participant Repo as SubscriptionRepository
    participant DB as MariaDB

    C->>Ctrl: POST /api/subscriptions/unsubscribe?token=...
    Ctrl->>Svc: unsubscribe(token)
    Svc->>Repo: findByRegistrationToken(token)
    Repo->>DB: SELECT por token
    alt existe
        Repo->>DB: DELETE
    else no encontrado
        Svc->>Svc: no-op
    end
    Ctrl-->>C: 204 No Content
```

### 3. Polling, Filtrado y Deduplicación

Consulta los últimos lanzamientos en la API de películas, valida cada ID contra `notified_movies`, persiste tanto películas notificadas como omitidas (`NOTIFIED` / `SKIPPED`) y despacha alertas push únicamente para títulos nuevos que cumplan el idioma y el puntaje mínimo en IMDb:

```mermaid
sequenceDiagram
    participant Sch as DynamicSchedulingCoordinator
    participant Poll as MoviePollingService
    participant API as API de Películas
    participant Repo as NotifiedMovieRepository
    participant DB as MariaDB
    participant Notif as NotificationService

    Sch->>Poll: pollMovies()
    Poll->>API: GET /api/v2/list_movies.json
    API-->>Poll: MovieResponse
    loop cada película
        Poll->>Repo: existsById(movieId)
        Repo->>DB: SELECT por movieId
        alt ya procesada
            Poll->>Poll: omitir
        else película nueva
            Poll->>Repo: saveAndFlush(película + estado + metadatos)
            Repo->>DB: INSERT notified_movies
            opt cumple idioma y minRating
                Poll->>Notif: sendMovieNotification(película)
            end
        end
    end
```

### 4. Envío de Notificaciones y Depuración de Tokens

Envía notificaciones a todos los dispositivos registrados, guarda un registro de auditoría en `multicast_deliveries` y elimina automáticamente tokens con errores terminales de FCM (`UNREGISTERED`, `SENDER_ID_MISMATCH`):

```mermaid
sequenceDiagram
    participant Notif as NotificationService
    participant SubSvc as SubscriptionService
    participant FCM as FirebaseMessaging
    participant DB as MariaDB

    Notif->>SubSvc: getAllSubscriptions()
    SubSvc->>DB: SELECT subscriptions
    DB-->>Notif: lista de tokens

    loop cada token
        Notif->>FCM: send(Message)
        alt éxito
            FCM-->>Notif: messageId
        else error terminal de token
            FCM-->>Notif: UNREGISTERED / SENDER_ID_MISMATCH
            Notif->>SubSvc: unsubscribe(token)
            SubSvc->>DB: DELETE subscription
        else error transitorio
            FCM-->>Notif: excepción
            Notif->>Notif: loguear y continuar
        end
    end
    Notif->>DB: INSERT resumen en multicast_deliveries
```

### 5. Backfill, Limpieza por Retención y Configuración en Vivo

- **Backfill de Metadatos (`MovieMetadataBackfillService`)**: Completa en lotes pequeños (`movie.backfill.batch-size`) los registros históricos sin póster, puntaje IMDb, año, idioma o estado, y se detiene automáticamente al finalizar; puede relanzarse manualmente con `POST /api/config/backfill/rerun`.
- **Limpieza por Retención (`MovieCleanupService`)**: Elimina registros de películas más antiguos que `movie.cleanup.retention-days` (por defecto `30` días) diariamente o bajo demanda con `POST /api/config/cleanup/run`.
- **Configuración Dinámica (`RuntimeConfigService` + `DynamicSchedulingCoordinator`)**: Persiste overrides en `app_settings` y reprograma polling, backfill y limpieza en caliente sin reiniciar el contenedor.

---

## Esquema de Base de Datos

Hibernate (`spring.jpa.hibernate.ddl-auto=update`) administra cuatro tablas en MariaDB:

| Tabla | Entidad | Propósito |
| :--- | :--- | :--- |
| `subscriptions` | `Subscription` | Tokens FCM registrados (`registration_token` único) y fecha de suscripción. |
| `notified_movies` | `NotifiedMovie` | Registro de deduplicación con `movie_id`, título, puntaje IMDb, idioma, año, póster/URL, estado (`NOTIFIED` / `SKIPPED`) y timestamps. |
| `app_settings` | `AppSetting` | Overrides clave-valor de configuración en caliente (`setting_key`, `setting_value`, `updated_at`) sobre los defaults de `application.properties`. |
| `multicast_deliveries` | `MulticastDelivery` | Historial de envíos multicast FCM (título, destinatarios totales, éxitos/fallos, tokens depurados, timestamp). |

---

## Referencia de API REST y SSE

### Rutas Públicas (Móvil y Healthchecks)

Accesibles sin `X-Admin-Token` incluso cuando `APP_ADMIN_TOKEN` está configurado:

| Método | Ruta | Descripción |
| :--- | :--- | :--- |
| `GET` | `/health` | Sonda liviana de salud que devuelve `200 OK` con `{"status":"UP"}`. |
| `POST` | `/api/subscriptions/subscribe?token=<FCM_TOKEN>` | Registra idempotentemente un token de dispositivo (`200 OK` + `SubscriptionResponse`; token vacío devuelve `400`). |
| `POST` | `/api/subscriptions/unsubscribe?token=<FCM_TOKEN>` | Elimina un token de dispositivo (no-op si no existe). Devuelve `204 No Content`. |
| `GET` | `/api/movies/recent` | Devuelve un array JSON con las películas notificadas en la ventana reciente (por defecto `15` días), ordenadas de más nueva a más antigua. |

### Rutas Administrativas Protegidas

Protegidas por `AdminApiAuthFilter` (comparación en tiempo constante contra `APP_ADMIN_TOKEN` vía `X-Admin-Token: <token>` o `Authorization: Bearer <token>` cuando está definido; Nginx inyecta `X-Admin-Token` automáticamente desde `ADMIN_API_TOKEN`):

| Método | Ruta | Descripción |
| :--- | :--- | :--- |
| `GET` | `/api/dashboard` | Resumen operativo: estado, `version`, uptime, conteos de suscriptores y películas, rating mínimo activo, telemetría del polling y último multicast. |
| `GET` | `/api/movies` | Tabla paginada, filtrable y ordenable (`page`, `size`, `status=ALL\|NOTIFIED\|SKIPPED`, `q`, `sortBy`, `sortDir`). |
| `GET` | `/api/config` | Devuelve la configuración activa, origen (`DEFAULT` vs `DATABASE`), estado en vivo de backfill/cleanup y parámetros de arranque de solo lectura. |
| `PUT` | `/api/config` | Valida atómicamente, persiste en `app_settings` y aplica uno o más ajustes en caliente (reprogramando tareas si corresponde). |
| `POST` | `/api/config/reset` | Elimina los overrides en `app_settings` y restaura los valores por defecto. |
| `POST` | `/api/config/backfill/rerun` | Reinicia el estado del backfill y dispara una ejecución inmediata. |
| `POST` | `/api/config/cleanup/run` | Ejecuta inmediatamente la limpieza de películas expiradas. |
| `GET` / `PUT` | `/api/config/min-rating` | Consulta o actualiza el rating mínimo de IMDb (`0.0`–`10.0`). |
| `GET` | `/api/logs/recent?limit=200` | Devuelve las últimas líneas del ring buffer en memoria (`Cache-Control: no-store`). |
| `GET` | `/api/logs/stream` | Stream SSE (`text/event-stream`) de logs en tiempo real con reanudación `Last-Event-ID` y heartbeats periódicos. |

---

## Dashboard Web y Reverse Proxy Nginx

El panel web reside en `frontend/` y corre como contenedor separado (`movie-notifier-web`) exponiendo el puerto **`5000`** en el host (`:80` dentro de Nginx):

- **Páginas**:
  - `/` (`Index.kt`): KPIs operativos, estado del polling, último multicast y consola de logs en vivo (`LogConsole.kt`).
  - `/movies` (`Movies.kt`): Historial completo de películas con búsqueda, paginación, ordenamiento y filtro por estado.
  - `/config` (`Config.kt`): Editor de configuración en caliente, restauración de defaults y disparadores manuales de backfill/limpieza.
- **Resolución de Base URL (`ApiClient.kt`)**:
  1. Lee `<meta name="mn-api-base" content="...">` del `<head>`. `frontend/Dockerfile` inyecta `<meta name="mn-api-base" content="">` en todos los HTML exportados para que producción use siempre rutas relativas same-origin (incluso accediendo por `http://localhost:5000`).
  2. Usa `http://localhost:10000` únicamente en desarrollo local con `kobweb run` (cuando no existe el meta tag en `localhost`/`127.0.0.1`).
  3. Usa same-origin (`""`) en cualquier host o dominio remoto.
- **Gateway Nginx (`frontend/nginx/default.conf.template`)**:
  - Usa el resolver DNS interno de Docker `resolver 127.0.0.11 valid=30s ipv6=off;` con variable `$backend_upstream` para que los reinicios del backend nunca generen errores 502 por IP cacheada.
  - Hace proxy de `/api/` y `/health` hacia `${BACKEND_UPSTREAM}` (por defecto `http://movie-notifier:10000` en la red Docker externa `movie-notifier-stack_default`), inyectando `X-Admin-Token` del lado del servidor.
  - Desactiva el buffering (`proxy_buffering off`, `X-Accel-Buffering: no`, `Cache-Control: no-cache, no-transform`) en `/api/logs/stream` para SSE en tiempo real detrás de Nginx y Cloudflare.
  - Fuerza revalidación (`Cache-Control: public, max-age=0, must-revalidate`) en `.js`/`.css` porque Kobweb exporta `site.js` sin hash.
  - Expone `/web-health` para healthchecks independientes del contenedor web.

---

## Referencia de Configuración

### Backend (`src/main/resources/application.properties`)

| Variable de Entorno | Propiedad | Valor por Defecto | Descripción |
| :--- | :--- | :--- | :--- |
| `SERVER_PORT` | `server.port` | `10000` | Puerto HTTP del backend |
| `APP_VERSION` | `app.version` | `dev` | Versión reportada en `/api/dashboard` (seteada en la imagen Docker) |
| `APP_ADMIN_TOKEN` | `app.admin.token` | *(vacío)* | Secreto compartido opcional que protege rutas administrativas |
| `APP_CORS_ALLOWED_ORIGINS` | `app.cors.allowed-origins` | `http://localhost:5000,http://127.0.0.1:5000` | Orígenes CORS permitidos para desarrollo local |
| `FIREBASE_SERVICE_ACCOUNT_FILE` | `firebase.service-account-file` | `${GOOGLE_APPLICATION_CREDENTIALS:serviceAccountKey.json}` | Ruta al JSON de credenciales de Firebase |
| `SPRING_DATASOURCE_DRIVER_CLASS_NAME` | `spring.datasource.driver-class-name` | `org.mariadb.jdbc.Driver` | Clase del driver JDBC |
| `SPRING_DATASOURCE_URL` | `spring.datasource.url` | *(requerido)* | URL JDBC completa de MariaDB |
| `SPRING_DATASOURCE_USERNAME` | `spring.datasource.username` | *(requerido)* | Usuario de base de datos |
| `SPRING_DATASOURCE_PASSWORD` | `spring.datasource.password` | *(requerido)* | Contraseña de base de datos |
| `HIKARI_MAX_POOL_SIZE` / `HIKARI_MIN_IDLE` | `spring.datasource.hikari.*` | `3` / `1` | Tamaño del pool HikariCP optimizado para baja memoria |
| `JPA_DDL_AUTO` | `spring.jpa.hibernate.ddl-auto` | `update` | Estrategia DDL de Hibernate (nunca `create*` en producción) |
| `MOVIE_POLLING_ENABLED` | `movie.polling.enabled` | `true` | Habilita o deshabilita el polling |
| `MOVIE_POLLING_DELAY_MS` | `movie.polling.fixed-delay-ms` | `60000` | Intervalo de polling en milisegundos |
| `MOVIE_MIN_RATING` | `movie.polling.min-rating` | `6.5` | Puntaje mínimo de IMDb para notificar |
| `MOVIE_REQUIRED_LANGUAGE` | `movie.polling.required-language` | `en` | Código de idioma requerido |
| `MOVIE_API_BASE_URL` | `movie.api.base-url` | `https://movies-api.accel.li/api/v2/` | URL base de la API de películas (requiere `/` final) |
| `MOVIE_API_CONNECT_TIMEOUT_MS` / `READ_TIMEOUT_MS` | `movie.api.*-timeout-ms` | `10000` / `15000` | Timeouts del cliente HTTP saliente |
| `MOVIE_RECENT_DAYS_WINDOW` | `movie.recent.days-window` | `15` | Días de ventana para `/api/movies/recent` |
| `MOVIE_BACKFILL_ENABLED` / `BATCH_SIZE` / `INITIAL_DELAY_MS` / `FIXED_DELAY_MS` | `movie.backfill.*` | `true` / `15` / `5000` / `30000` | Parámetros del backfill de metadatos |
| `MOVIE_CLEANUP_ENABLED` / `RETENTION_DAYS` / `INITIAL_DELAY_MS` / `INTERVAL_MS` | `movie.cleanup.*` | `true` / `30` / `60000` / `86400000` | Limpieza de películas expiradas por retención |
| `MOVIE_LOGS_BUFFER_SIZE` / `MAX_SSE_CLIENTS` / `SSE_HEARTBEAT_MS` | `movie.logs.*` | `400` / `10` / `20000` | Límites del ring buffer y clientes SSE |
| `TASK_SCHEDULING_POOL_SIZE` | `spring.task.scheduling.pool.size` | `4` | Tamaño del pool del scheduler de Spring |

### Dashboard Web (`docker-compose.web.yml` / `frontend/Dockerfile`)

| Variable de Entorno | Valor por Defecto | Descripción |
| :--- | :--- | :--- |
| `WEB_PORT` | `5000` | Puerto del host mapeado al puerto `80` del contenedor |
| `BACKEND_UPSTREAM` | `http://movie-notifier:10000` | URL del backend alcanzable desde Nginx (sin barra final) |
| `BACKEND_NETWORK` | `movie-notifier-stack_default` | Red Docker externa compartida con el stack del backend |
| `ADMIN_API_TOKEN` | *(vacío)* | Inyectado por Nginx como header `X-Admin-Token` en llamadas `/api/` |

---

## Inicio Rápido: Desarrollo Local

### 1. Configurar Credenciales de Firebase
1. En [Firebase Console](https://console.firebase.google.com/) > **Project settings** > **Service accounts**, generá una clave privada para Java Admin SDK.
2. Guardala como `./serviceAccountKey.json` (ignorado por Git).

### 2. Configurar Base de Datos Local
```bash
cp src/main/resources/application-local.properties.example src/main/resources/application-local.properties
```
Editá `src/main/resources/application-local.properties` con tus credenciales locales de MariaDB (`application.properties` lo importa automáticamente vía `spring.config.import=optional:classpath:application-local.properties`).

### 3. Levantar Backend y Frontend
- **Backend (Java 25, puerto `10000`)**:
  ```bash
  ./gradlew test
  ./gradlew bootRun
  ```
- **Frontend (JDK 21 + Kobweb CLI `0.9.23`, puerto `5000`)**:
  ```bash
  cd frontend/site
  kobweb run
  ```
- También podés usar las run configurations preconfiguradas en `.run/` (**Dev FullStack (Backend + Frontend)**).

---

## Compilación y Cross-Compilación Nativa

### Modo JVM
```bash
./gradlew clean test
./gradlew bootRun
```

### Binario Nativo AMD64 (GraalVM 25 local)
```bash
./build-native.sh
./build/native/nativeCompile/movie-notifier-native
```

### Binario Nativo ARM64 Multi-Arch (Docker Buildx)
Cross-compila un binario nativo ARM64 y empaqueta la imagen Docker sin requerir hardware ARM local:
```bash
./build-native.sh aarch64
docker load -i build/native/docker/movie-notifier-native-latest-arm64.tar
```

Opciones soportadas por `./build-native.sh`:

| Variable | Valor por Defecto | Descripción |
| :--- | :--- | :--- |
| `IMAGE_REPO` | `movie-notifier-native` | Nombre del repositorio de la imagen Docker |
| `IMAGE_TAG` | `latest` | Tag de la imagen Docker |
| `IMAGE_TAR_PATH` | `build/native/docker/...` | Ruta de salida del archivo `.tar` exportado |
| `ARM64_MARCH` | `compatibility` | Baseline de CPU ARM64 (`compatibility` evita instrucciones ARMv8.1 LSE para Raspberry Pi 4) |
| `ARM64_NO_CACHE` | `false` | Fuerza compilación limpia (`--no-cache`) |

### Export Estático del Frontend e Imagen Docker
```bash
cd frontend/site
kobweb export --layout static --notty
cd ..
docker build -t movie-notifier-web:local .
```

---

## Pipeline CI/CD y GitOps

El repositorio utiliza un esquema **`master` libre de bots + rama huérfana `deploy`** para que `development` y `master` nunca se desincronicen tras un despliegue:

```text
development ──► master (solo commits humanos)
                   │
                   ├──► .github/workflows/release-arm64.yml (ubuntu-24.04-arm)
                   │      • Ejecuta ./gradlew test y nativeCompile (ARM64 compatibility)
                   │      • Calcula SemVer desde tags Git v*.*.* + Conventional Commits
                   │      • Publica ghcr.io/martinrevert/movie-notifier:<semver> y :latest
                   │      • Actualiza docker-compose.yml en rama huérfana `deploy`
                   │      • Crea tag Git v<semver> (sin crear GitHub Releases)
                   │
                   └──► .github/workflows/release-web-arm64.yml (ubuntu-latest)
                          • Exporta sitio estático Kobweb
                          • Construye imagen Nginx multi-arch (arm64/amd64)
                          • Publica ghcr.io/martinrevert/movie-notifier-web:<short-sha> y :latest
                          • Actualiza docker-compose.web.yml en rama huérfana `deploy`
                   │
                   ▼
          Portainer GitOps (polling sobre `refs/heads/deploy` cada 5m)
            • Stack `movie-notifier-stack` -> docker-compose.yml
            • Stack `movie-notifier-web`   -> docker-compose.web.yml (puerto 5000)
```

---

## Opciones de Despliegue en Producción

### 1. Portainer GitOps (Recomendado)
Desplegar ambos stacks apuntando a `refs/heads/deploy` con auto-update habilitado (`ForcePullImage: true`):
1. **`movie-notifier-stack`** (`docker-compose.yml`):
   - Crear previamente el volumen Docker externo `firebase_secret_vol` conteniendo `serviceAccountKey.json`.
   - Configurar variables: `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD` y opcionalmente `APP_ADMIN_TOKEN`.
2. **`movie-notifier-web`** (`docker-compose.web.yml`):
   - Configurar variables: `WEB_PORT=5000`, `BACKEND_UPSTREAM=http://movie-notifier:10000`, `BACKEND_NETWORK=movie-notifier-stack_default` y opcionalmente `ADMIN_API_TOKEN` (coincidente con `APP_ADMIN_TOKEN`).

### 2. Docker Compose (Manual)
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

### 4. Bare-Metal / VM Linux (Systemd)
Colocar el binario nativo en `/opt/movie-notifier/movie-notifier-native`, restringir permisos de `serviceAccountKey.json` con `chmod 600` y crear `/etc/systemd/system/movie-notifier.service`:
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
Habilitar con `sudo systemctl daemon-reload && sudo systemctl enable --now movie-notifier`.

---

## Resolución de Problemas y FAQ

- **Raspberry Pi 4 falla con `required CPU features ... [FP, ASIMD, CRC32, LSE]`**: Recompilar con `ARM64_MARCH=compatibility ./build-native.sh aarch64 --no-cache` para apuntar a ARMv8.0 (Cortex-A72).
- **`Firebase service account file not found`**: Verificar que `serviceAccountKey.json` exista en la raíz en local, o en el volumen `firebase_secret_vol` montado en `/run/secrets/serviceAccountKey.json` en Docker.
- **El dashboard devuelve `502 Bad Gateway` en `/api/*`**: Confirmar que `movie-notifier` y `movie-notifier-web` compartan la red `movie-notifier-stack_default` y que `BACKEND_UPSTREAM` apunte a `http://movie-notifier:10000`.
- **Los logs en vivo (`/api/logs/stream`) se bufferean o se cortan**: Asegurar que proxies intermedios (Cloudflare / Nginx) no buffereen SSE; `default.conf.template` ya establece `proxy_buffering off` y `X-Accel-Buffering: no`.
- **Notificaciones duplicadas tras un reinicio**: Verificar persistencia de MariaDB y que `spring.jpa.hibernate.ddl-auto` esté en `update` (nunca `create` ni `create-drop`).
- **Errores de token en FCM**: Confirmar que las apps móviles usen el mismo proyecto de Firebase que `serviceAccountKey.json`. Los errores terminales (`UNREGISTERED`, `SENDER_ID_MISMATCH`) se depuran automáticamente.

---

## Seguridad y Buenas Prácticas

- **Nunca commitear secretos**: Mantener `serviceAccountKey.json` y `application-local.properties` fuera de Git y de los contextos Docker.
- **Montajes de secretos en solo lectura**: Montar siempre credenciales de Firebase con `:ro`.
- **Defensa en profundidad para APIs admin**: Combinar Cloudflare Access (o exposición LAN en puerto `5000`) con `APP_ADMIN_TOKEN` / `ADMIN_API_TOKEN` para proteger mutaciones y logs sin exponer secretos al JS del navegador.
- **Backend en loopback**: `docker-compose.yml` expone `127.0.0.1:10000:10000` en el host y deja el puerto `10000` accesible internamente por la red Docker compartida.
- **Usuario de BD con mínimos privilegios**: Limitar los permisos del usuario MariaDB exclusivamente a la base `subscriptions`.
