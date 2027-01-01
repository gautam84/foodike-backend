# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Build & Run Commands

```bash
# Run the application (starts on http://localhost:8080, Swagger UI at /docs)
./gradlew :app:run

# Build the deployable fat jar -> app/build/libs/foodike.jar
./gradlew :app:buildFatJar

# Compile all modules
./gradlew compileKotlin

# Run all tests
./gradlew test

# Run a specific test class
./gradlew :tests:test --tests "com.example.foodike.integration.ApplicationModuleTest"

# Static analysis (detekt + ktlint rules) — CI fails on new findings
./gradlew detekt
./gradlew detekt --auto-correct   # fix formatting

# Run a specific test method
./gradlew :tests:test --tests "com.example.foodike.integration.ApplicationModuleTest.otpAuthFlowIssuesRotatesAndRevokesTokens"
```

## Architecture

Modular monolith — Kotlin/Ktor with hexagonal (ports & adapters) per service. Each service module is shaped as a future microservice with explicit extraction seams.

### Module Layout

- **`app/`** — Composition root. Ktor entry point, plugin installation (`plugins/`), Koin wiring. `Application.kt` calls `configureInfrastructure()` (DB, Redis, Koin) then `configureAuthentication()` (JWT) then routing/middleware.
- **`shared/`** — Cross-cutting concerns. `common` (exceptions, value objects), `events` (EventBus interface), `auth` (JWT generation/validation, `UserPrincipal`), `persistence` (Exposed `dbQuery`, `DatabaseFactory`, Flyway `runMigrations`), `storage` (`ObjectStorage`: local disk or S3-compatible; `ImageUploader` and multipart image parsing).
- **`services/`** — Business modules. Each follows `domain/` (model, port, service), `infrastructure/` (persistence, auth adapters), `api/` (routes, DTOs), `di/` (Koin module).
- **`tests/`** — Integration tests using Ktor `testApplication`. Use `foodikeTest(overrides = mapOf(...)) { }` from `TestSupport.kt`: it loads `application.yaml` and merges config overrides (no `application { module() }` — the YAML auto-triggers the module). Helpers there cover OTP login, seeding restaurants and placing orders. Docker-only tests (Testcontainers Postgres, S3Mock) skip themselves via `Assume` when Docker is absent.
- **`deploy/`** and **`.github/workflows/`** — VPS deployment (systemd + Caddy, no Docker) and CI/CD. See `deploy/README.md`.

### Critical Dependency Rule

Service modules depend only on `shared/` — **never on each other**. Cross-service data flows through port interfaces (in domain layer) or the EventBus. `ArchitectureTest` (ArchUnit) enforces this, plus:
- a service's `domain/` must not import Ktor, Exposed, Koin, Lettuce, MinIO or its own `infrastructure/`, `api/` or `di/`;
- `api/` must not import `infrastructure/`.

Fix violations by adding a port; don't weaken the rule.

### Static analysis

Detekt uses `config/detekt/detekt.yml` plus a per-module `detekt-baseline.xml` of findings that existed before it was adopted. New code must pass without new baseline entries. Gradle runs on JDK 17 (`gradle/gradle-daemon-jvm.properties`), because Detekt 1.23 cannot run on newer JDKs.

### Configuration

Single source of truth: `app/src/main/resources/application.yaml` with `${ENV_VAR:default}` syntax. Environment variables override defaults. No `.env` file in the runtime chain. `.env` is gitignored. `APP_ENV=production` runs `verifyProductionConfig()` (`app/plugins/ProductionGuard.kt`), which refuses unsafe defaults. New settings that must not keep their dev default in production belong there.

### Database & migrations

Schema is owned by Flyway SQL in `shared/persistence/src/main/resources/db/migration` (`V1__baseline.sql`, `V2__…`). Never use `SchemaUtils.create`. When you change an Exposed table, add a new `V<n>__*.sql` and register any new table in `app/plugins/SchemaTables.kt` (`AllTables`). `FlywayMigrationTest` fails if the migrations and the Exposed definitions drift. Tests run on H2 in PostgreSQL mode, so keep SQL portable between H2 and Postgres (no PostGIS).

### DI Pattern

Koin is installed in `configureInfrastructure()`. Infrastructure singletons (database, Redis, JWT, auth properties) are registered in `app/plugins/Authentication.kt`. Service-level bindings live in each service's `di/` module (e.g., `userModule`). Routes use `inject<T>()` from `koin-ktor`.

### Auth Flow

OTP-based phone auth + Google sign-in (`auth.sso.google.mode`: stub or live). Phones in `ADMIN_PHONES` are promoted to ADMIN on sign-in; admins change roles through `/api/v1/admin/users/{id}/role`. Roles are read from the DB on refresh, so a change applies on the next token refresh. `AuthService` orchestrates OTP send/verify, token issuance, refresh rotation, and logout. OTP challenges and rate limits use Redis with in-memory fallback. Refresh tokens are BCrypt-hashed in the database; OTPs are SHA-256 hashed in Redis/memory. Protected routes use Ktor's `authenticate("auth-jwt")` block.

### Redis Fallback

If Redis is unavailable at startup, the app logs a warning and uses `InMemory*Store` implementations for OTP challenges and rate limiting. The decision is made once at boot in `initializeRedis()`.

### EventBus

`InProcessEventBus` (SharedFlow-based) today. Designed to swap to a broker-backed implementation for microservice extraction. Consumers (`OrderEventConsumer`, tracking, notification) are started from `app/plugins` after Koin is up. Key flows:
- `payment.verified` confirms the order.
- Courier PICKED_UP/DELIVERED (`delivery.status_changed`) moves the order forward.
- `order.status_changed` triggers notifications and cancels tracking.

### Authorization

Ownership checks live in each service's domain layer, not in the routes:
- A restaurant owner manages only their own restaurants and those restaurants' orders.
- A courier claims deliveries only for themselves, and only the assigned courier reports location.
- ADMIN can do everything.

Upload endpoints check authorization **before** reading the request body.

### Error reporting

`app/plugins/ErrorReporting.kt` forwards every ERROR-level log to Sentry when `SENTRY_DSN` is set. To report a failure, log it at ERROR with its exception; don't call Sentry directly.
