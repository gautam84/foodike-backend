# Foodike Backend

Backend for a food delivery app, written in Kotlin with Ktor. It covers phone sign-in, restaurants and menus, cart and checkout, Razorpay payments, live courier tracking over WebSocket, and push notifications. It is a modular monolith: each service module is shaped so it can later be split out as a microservice without rewriting business logic.

## What it does

| Area | Features |
|---|---|
| **Auth** | Phone OTP (console or Twilio), Google sign-in, JWT access tokens (15 min) and rotating refresh tokens (30 days), logout. Roles: `CUSTOMER`, `RESTAURANT_OWNER`, `DELIVERY`, `ADMIN`. |
| **Users** | Profile, avatar upload, saved addresses with a default |
| **Restaurants** | Create/edit (owners), opening hours, menu categories and items, photos, search by name, cuisine and city, **nearby search** by coordinates with distance, reviews and ratings |
| **Orders** | Single-restaurant cart, checkout with delivery fee and minimum order, status flow, cancellation, restaurant order queue |
| **Payments** | Razorpay orders, signature verification, refunds (admin). A verified payment confirms the order automatically |
| **Tracking** | Couriers see open deliveries and claim them; location pings; live WebSocket feed for customers. Courier pick-up and hand-over move the order along |
| **Notifications** | In-app inbox with unread count, FCM push to every registered device, with stale tokens pruned. Sends the owner "New order" and the customer every status change |
| **Admin** | List users and change roles; bootstrap admins with `ADMIN_PHONES` |
| **Ops** | `/health`, `/ready` (DB + Redis), Prometheus `/metrics`, optional Sentry error reporting, Flyway migrations, per-client rate limiting, production config guard, OpenAPI docs at `/docs` |

### Order lifecycle

```
customer                restaurant owner            courier
────────                ────────────────            ───────
POST /orders  ─▶ CREATED
POST /payments + /verify ─▶ CONFIRMED  ──▶ "New order" push
                          PATCH status PREPARING
                                                    GET /track/available
                                                    POST /track/{id}/courier (self)
                                                    PATCH PICKED_UP ─▶ OUT_FOR_DELIVERY
                                                    POST location … (WS to customer)
                                                    PATCH DELIVERED ─▶ DELIVERED
```

## Run locally

Requires JDK 17+. Nothing else: without configuration it uses in-memory H2 (in PostgreSQL mode), falls back to in-memory stores when Redis is absent, prints OTPs to the console and simulates payments.

```bash
./gradlew :app:run                 # http://localhost:8080, Swagger UI at /docs
```

To try the API, sign in with any phone number. The OTP is printed in the log (`Foodike OTP for +91…`):

```bash
curl -X POST localhost:8080/api/v1/auth/send-otp -H 'Content-Type: application/json' -d '{"phone":"+919999900000"}'
curl -X POST localhost:8080/api/v1/auth/verify-otp -H 'Content-Type: application/json' -d '{"phone":"+919999900000","otp":"<from log>"}'
```

Start with `ADMIN_PHONES=+919999900000 ./gradlew :app:run` to sign in as an admin, then promote other users to owner or courier with `PATCH /api/v1/admin/users/{id}/role`. The new role applies on their next token refresh.

To run against PostgreSQL:

```bash
createdb foodike
DB_URL=jdbc:postgresql://localhost:5432/foodike DB_DRIVER=org.postgresql.Driver DB_USER=$USER ./gradlew :app:run
```

Flyway applies the migrations in `shared/persistence/src/main/resources/db/migration` at startup.

## Tests and checks

```bash
./gradlew test                                              # everything
./gradlew :tests:test --tests "*.OrderOwnershipTest"        # one class
./gradlew detekt                                            # static analysis + ktlint formatting rules
./gradlew detekt --auto-correct                             # fix formatting
```

- **Detekt:** rules live in `config/detekt/detekt.yml`. Each module's existing findings are recorded in its `detekt-baseline.xml`, so new code must be clean. Don't add to a baseline to silence new findings.
- **`ArchitectureTest`:** checks with ArchUnit that services never depend on each other, `shared/*` never depends on services, domain code stays free of Ktor, Exposed, Koin and adapters, and routes don't use repositories directly.
- **CI:** both checks run on every PR. Dependabot opens weekly update PRs.
- **JDK:** Gradle itself runs on JDK 17 (`gradle/gradle-daemon-jvm.properties`), matching CI and the server, because Detekt can't run on newer JDKs.

The integration tests start the whole app with Ktor `testApplication`. The PostgreSQL migration test and the S3 test (Adobe S3Mock) use Testcontainers and are **skipped when Docker isn't running**. Set `FOODIKE_TEST_PG_URL`, `FOODIKE_TEST_PG_USER` and `FOODIKE_TEST_PG_PASSWORD` to run the PostgreSQL test against an existing database instead.

## Configuration

All settings live in `app/src/main/resources/application.yaml` as `${ENV_VAR:default}`, so environment variables override the defaults. [`.env.example`](.env.example) lists them for local use. [`deploy/foodike.env.example`](deploy/foodike.env.example) is the production template, with notes on each setting.

| Variable | Default | Notes |
|---|---|---|
| `APP_ENV` | `development` | `production` refuses to start with the default `JWT_SECRET`, a non-PostgreSQL DB or localhost media URLs |
| `DB_URL` / `DB_DRIVER` / `DB_USER` / `DB_PASSWORD` | H2 in-memory | `jdbc:postgresql://…` + `org.postgresql.Driver` in production |
| `DB_MAX_POOL_SIZE` | `10` | |
| `REDIS_URL` | `redis://127.0.0.1:6379` | Optional; falls back to memory (single instance only) |
| `JWT_SECRET` | `local-dev-secret` | At least 32 random characters in production |
| `JWT_ISSUER` / `JWT_AUDIENCE` | `foodike` / `foodike-clients` | |
| `ADMIN_PHONES` | | Comma-separated E.164 phones that become ADMIN on sign-in |
| `OTP_PROVIDER` | `console` | `twilio` + `TWILIO_ACCOUNT_SID`, `TWILIO_AUTH_TOKEN`, `TWILIO_FROM_NUMBER` |
| `AUTH_SSO_GOOGLE_MODE` | `stub` | `live` + `GOOGLE_OAUTH_CLIENT_ID` |
| `PAYMENTS_RAZORPAY_MODE` | `stub` | `live` + `RAZORPAY_KEY_ID`, `RAZORPAY_KEY_SECRET` |
| `PUSH_PROVIDER` | `log` | `fcm` + `FIREBASE_CREDENTIALS_FILE` (service-account JSON) and `FIREBASE_PROJECT_ID` |
| `STORAGE_PROVIDER` | `local` | `local` stores in `STORAGE_LOCAL_DIR` and serves at `/media`; `s3` uses `S3_ENDPOINT`, `S3_REGION`, `S3_BUCKET`, `S3_ACCESS_KEY`, `S3_SECRET_KEY` |
| `STORAGE_PUBLIC_BASE_URL` | `http://localhost:8080/media` | Public URL prefix written into image URLs |
| `STORAGE_MAX_UPLOAD_BYTES` | `5242880` | JPEG, PNG and WebP only (detected from the file's bytes) |
| `CORS_ALLOWED_HOSTS` | `*` | Comma-separated browser origins, such as `https://admin.foodike.app` |
| `RATE_LIMIT_PER_MINUTE` | `300` | Per client IP; an OTP send costs 20 |
| `LOG_LEVEL` | `INFO` | |
| `SENTRY_DSN` | | Set to report every ERROR log (unhandled exceptions included) to Sentry; empty disables |
| `SENTRY_RELEASE` | | Release tag on Sentry events; set automatically on deploy |

## Deploy

`main` deploys automatically to a single Ubuntu VPS, without Docker: GitHub Actions tests and builds `foodike.jar`, copies it over SSH, restarts the systemd service, and rolls back if it doesn't come up healthy. Caddy terminates TLS and serves uploaded images. See **[deploy/README.md](deploy/README.md)** for the one-time server setup, the GitHub secrets, and operations.

```bash
./gradlew :app:buildFatJar         # app/build/libs/foodike.jar
java -jar app/build/libs/foodike.jar
```

A `Dockerfile` is included for container hosts.

## Architecture

```
app/                      composition root: Ktor plugins, Koin wiring, cross-service adapters
shared/
  common/                 exceptions, value objects
  events/                 EventBus + event contracts
  auth/                   JWT issue/verify, UserPrincipal
  persistence/            DataSource, Flyway migrations (db/migration), dbQuery
  storage/                ObjectStorage (local disk / S3-compatible), image upload handling
services/
  user-service/           OTP + SSO auth, profiles, addresses, admin
  restaurant-service/     restaurants, hours, menus, reviews, geo search
  order-service/          cart, checkout, order status, ownership rules
  payment-service/        Razorpay gateway, verification, refunds
  notification-service/   inbox, device tokens, FCM push
  tracking-service/       delivery sessions, courier location, WebSocket feed
tests/                    integration tests (Ktor testApplication)
```

Each service is laid out as `domain/` (models, ports, services), `infrastructure/` (Exposed repositories, gateways), `api/` (routes, DTOs) and `di/` (Koin module).

**Dependency rule:** services depend only on `shared/*` and never on each other. When one needs another's data (for example, order needs menu prices), it calls a port interface. The `app/adapters` implementation of that port reads from the other module. Asynchronous flows go through the `EventBus`: `order.status_changed`, `payment.verified`, `delivery.status_changed` and others.

### Extraction seams

To split a service out:

1. Give it its own `Application.kt`.
2. Swap `InProcessEventBus` for a broker-backed bus.
3. Replace the `app/adapters` port implementations with HTTP clients.
4. Point it at its own database.
5. Route to it from a gateway.

Its business logic doesn't change.
