# Tomato Live — Order Dispatch & Real-Time Rider Tracking Backend

[Live app](https://tomato-live-six.vercel.app/) · [Swagger UI](https://tomato-live-six.vercel.app/docs) · [OpenAPI JSON](https://tomato-live-six.vercel.app/v3/api-docs) · [Health](https://tomato-live-six.vercel.app/actuator/health)

### Run a delivery from the login page

Choose **Run a live delivery demo**. The server creates a simulated customer, kitchen and courier in Chennai. A signed test payment unlocks the kitchen, RabbitMQ dispatches an offer, and the map follows simulated GPS through the real tracking stream. No money changes hands. Each demo rider can only receive that demo's order. The random viewing link expires after ten minutes. Starting a demo requires evaluation mode and is limited to three starts per minute per identity and 60 per hour globally.

In **Admin > Dispatch**, expand an offer to inspect the radius, candidate counts, assigned rank and route estimate. Filter by order UUID to follow retries. **Admin > Overview** shows acceptance percentiles for offers created in the last hour, current queue and outbox lag, and live capacity checks. These aggregates include synthetic orders. Stream and support counters are local to each API process. The worker samples queue depth every five seconds, excluding unacknowledged messages. Only the worker publishes outbox messages in a split deployment. API health goes down if Redis has no confirmed broker sample with an active consumer for 30 seconds. This keeps HTTP replicas off the limited broker connection pool.

### What happens under pressure

- The worker checks overdue READY orders every two seconds. After twelve seconds it can requeue up to 50 at a time, skipping locked rows, pending offers and unpublished requests. Rechecks have a six-second cooldown. Rejections and expiry enqueue retries transactionally.
- The search compares waiting demand with free slots in a 0.05 degree grid cell, sampling up to 512 nearby riders. At 1.5 orders per free slot or no supply it expands the radius by 50%, capped at 20 km.
- Pairwise batching evaluates pickup and drop sequences using straight-line distances. A route must save distance, add at most 2 km and delay either delivery by at most five minutes to earn a ranking preference. This is a pairwise estimate. It does not solve a complete multi-order road route.
- Order lists support zero-based page and size parameters with a maximum of 200 rows. The server pipelines rider lookups, removes stale locations atomically and scopes rate limits by authenticated user or anonymous IP.

### Production test · 25 December 2026

On the public Vercel URL, 100 synthetic riders accepted 300 of 300 orders in 94.94 seconds after seeding. All 50 customer accounts returned matching assignments. Each rider carried three orders. No duplicate accepts, capacity violations or HTTP errors were observed. [Method, limitations and latency percentiles](PERFORMANCE.md)

### Local verification · 25 December 2026

| Experiment | Result |
|---|---|
| 300 READY orders, 100 riders, two slots each | 200 distinct orders assigned across 100 riders. All slots filled. |
| Two dispatch calls per order, two acceptance attempts per offer | Zero duplicate active assignments and zero capacity violations in PostgreSQL. |
| 100 nearby riders with batching enabled | Batched supply and active-order reads. Demand, prior offers, initial order checks and reservation locks are separate. |
| Vite entry JavaScript | 326 kB entry plus 93 kB forms and 111 kB query modules before gzip. Maps and admin charts load separately. |

The race used PostgreSQL 16, Redis 7 and RabbitMQ 3.13 in Testcontainers. It deliberately disabled the queue consumer and invoked the dispatch service concurrently. The 100 remaining orders had no available slots. This run verifies contention handling. See the production test above for end-to-end HTTP results.

See the [20-minute walkthrough](WALKTHROUGH.md) and [architecture notes](ARCHITECTURE.md).

## 1. Project Overview

**Tomato Live** is a high-concurrency food delivery order dispatch and real-time rider tracking backend designed for a city processing **50,000 orders/day**. When a restaurant marks an order `READY`, the asynchronous dispatch worker finds the nearest available online rider within seconds while guaranteeing:

- **Zero double assignments** (one order can never be assigned to two riders).
- **Strict rider carrying capacity enforcement** (`active_order_count + reserved_offer_count <= capacity`).
- **Exact 30-second offer expiry** (late acceptances are rejected with `409 Conflict` and re-dispatched).
- **60-second rider offline detection** (silent riders are evicted from Redis GEO and never offered orders).
- **Live customer tracking via SSE** with Haversine baseline ETA updates distributed across instances via Redis Pub/Sub.
- **HMAC-SHA256 authenticated & idempotent payment webhooks** with timestamp and replay protection.
- **Grounded AI customer support** backed by 5 real database/service tools + delay classification + deterministic fallback.

---

## 2. Architecture

Tomato Live is implemented as a **modular monolith** where the same Spring Boot JAR runs as two independent processes via Spring profiles:
- `SPRING_PROFILES_ACTIVE=api`: HTTP REST API, SSE gateway, and transactional outbox publisher.
- `SPRING_PROFILES_ACTIVE=worker`: RabbitMQ dispatch consumer, 1-second offer expiry processor, and 5-second rider offline detector.
- `SPRING_PROFILES_ACTIVE=all` (default): Runs both in a single process for local dev or single-container testing.

See [ARCHITECTURE.md](ARCHITECTURE.md) for full Mermaid diagrams, ER schema, locking proofs, and trade-offs.

---

## 3. Technology Stack

- **Language & Runtime**: Java 21, Spring Boot 3.4.3, Maven
- **Database**: PostgreSQL 16 + Flyway migrations
- **Geospatial, Heartbeats, Pub/Sub & Rate Limiting**: Redis 7 (`GEOADD`, `GEOSEARCH`, `ZSET`, Pub/Sub)
- **Async Messaging**: RabbitMQ 3.13 (durable queues, persistent messages, publisher confirms, manual acks, retry + DLQ)
- **Realtime**: Server-Sent Events (Spring MVC `SseEmitter` + Redis Pub/Sub)
- **AI Support**: Groq OpenAI-compatible HTTP client with native function/tool calling + deterministic fallback
- **API Docs & Monitoring**: Springdoc OpenAPI (`/docs`), Spring Actuator (`/actuator/health`)
- **Testing**: JUnit 5, Mockito, Spring Boot Test, Testcontainers (PostgreSQL, Redis, RabbitMQ)

---

## 4. Prerequisites

- Java 21+ (Maven compiles with `<maven.compiler.release>21</maven.compiler.release>`)
- Maven 3.9+
- Docker & Docker Compose
- Python 3.10+ (for the zero-dependency load simulator)

---

## 5. Local Setup (Without Docker for App)

1. Copy `.env.example` to `.env`. Set independent random values for `JWT_SECRET` and `PAYMENT_WEBHOOK_SECRET` using at least 32 random bytes each. Set database and broker passwords. Export the values into your shell for Maven and the simulator. Compose reads `.env` automatically. For evaluation, use the prescribed payment signing value from the brief.

   Start infrastructure services:
   ```bash
   docker compose up -d postgres redis rabbitmq
   ```
2. Run the application (both API + Worker in one process):
   ```bash
   mvn spring-boot:run
   ```
3. Verify health and Swagger docs:
   - Health: `http://localhost:8080/actuator/health`
   - OpenAPI / Swagger UI: `http://localhost:8080/docs`

---

## 6. Docker Setup (Full Stack: Frontend + API + Worker + Postgres + Redis + RabbitMQ)

Complete the `.env` setup above before running Compose. Never use a frontend environment variable for the Groq key. The browser sends its support question to Tomato, and only the API calls Groq.

```bash
docker compose up --build -d
docker compose ps
```

- Frontend SPA listens on `http://localhost:3000` (Nginx proxies `/api/*` and SSE streams to `api:8080`)
- API container listens on `http://localhost:8080`
- Worker health endpoint listens on `http://localhost:8081/actuator/health` (internal)
- RabbitMQ Management UI: `http://localhost:15672`

### Running the Frontend Locally (Vite Dev Server)

```bash
cd frontend
cp .env.example .env
npm install
npm run dev      # http://localhost:5173
npm test         # Vitest + React Testing Library
npm run build    # TypeScript check + production Vite bundle
```

See [FRONTEND_INTEGRATION.md](FRONTEND_INTEGRATION.md) for the complete screen-to-endpoint contract mapping.

To stop and clean up:
```bash
docker compose down -v
```

---

## 7. Environment Variables

| Variable | Default | Description |
|---|---|---|
| `SERVER_PORT` | `8080` | HTTP port for API |
| `SPRING_PROFILES_ACTIVE` | `all` | `api`, `worker`, or `all` |
| `DB_HOST` / `DB_PORT` / `DB_NAME` / `DB_USER` / `DB_PASSWORD` | `localhost` / `5432` / `tomato` | PostgreSQL connection |
| `REDIS_HOST` / `REDIS_PORT` / `REDIS_PASSWORD` | `localhost` / `6379` | Redis connection |
| `RABBITMQ_HOST` / `RABBITMQ_PORT` / `RABBITMQ_USER` / `RABBITMQ_PASSWORD` | `localhost` / `5672` / `tomato` | RabbitMQ connection |
| `JWT_SECRET` | Required | HS256 signing secret (>= 32 chars in production) |
| `JWT_EXPIRATION_SECONDS` | `86400` | JWT TTL in seconds |
| `PAYMENT_WEBHOOK_SECRET` | Required | HMAC-SHA256 webhook verification secret |
| `PAYMENT_WEBHOOK_TOLERANCE_SECONDS` | `300` | Max allowed clock skew / replay window |
| `DISPATCH_INITIAL_RADIUS_KM` | `5.0` | Initial Redis GEOSEARCH radius |
| `DISPATCH_MAX_RADIUS_KM` | `20.0` | Maximum expanded search radius |
| `DISPATCH_OFFER_TTL_SECONDS` | `30` | Exact offer validity window |
| `RIDER_OFFLINE_THRESHOLD_SECONDS` | `60` | Silence duration before rider is marked OFFLINE |
| `TRACKING_DEFAULT_SPEED_KMH` | `25.0` | Baseline rider speed for Haversine ETA |
| `RATE_LIMIT_ENABLED` | `true` | Enable Redis-backed rate limiting (HTTP 429) |
| `RATE_LIMIT_REQUESTS_PER_MINUTE` | `600` | Per-actor/IP requests per minute |
| `DISPATCH_BATCHING_ENABLED` | `true` | Bonus route-aware batching preference |
| `DISPATCH_SURGE_ENABLED` | `true` | Bonus surge-aware search radius expansion |
| `GROQ_API_KEY` / `GROQ_MODEL` | Groq GPT-OSS 20B | Optional LLM provider; deterministic fallback works without key |
| `ENABLE_EVAL_ENDPOINTS` | `false` | Enables `POST /api/eval/actors` when `true` |

---

## 8. `.env.example` Reference

See [`.env.example`](.env.example) for a complete template with safe placeholder values. Never commit `.env` or real secrets.

---

## 9. Database Migration Instructions

Flyway migrations live in `src/main/resources/db/migration/` (starting with `V1__init_schema.sql`).
Hibernate runs with `spring.jpa.hibernate.ddl-auto=validate`, so Flyway automatically executes and validates all schema migrations on startup.

---

## 10. API Endpoint Documentation

Interactive Swagger UI is served at **`GET /docs`**.

| Method | Path | Auth / Role | Description |
|---|---|---|---|
| `POST` | `/api/auth/register` | Public | Register `CUSTOMER`, `RESTAURANT` or `RIDER`. Admin access requires provisioning. |
| `POST` | `/api/auth/login` | Public | Authenticate and receive Bearer JWT |
| `POST` | `/api/orders` | `CUSTOMER` | Create order (requires `Idempotency-Key` header) |
| `POST` | `/api/orders/{id}/status` | Owner / Assigned Rider / `ADMIN` | Transition order state machine |
| `GET` | `/api/orders/{id}` | Owner / Assigned Rider / `ADMIN` | Fetch order (`id`, `status`, `total`, items, etc.) |
| `POST` | `/api/riders/{id}/location` | `RIDER` (self) / `ADMIN` | Ingest rider GPS ping |
| `GET` | `/api/riders/{id}/offers` | `RIDER` (self) / `ADMIN` | List valid pending offers (`{"offers": [{"offer_id", "order_id"}]}`) |
| `POST` | `/api/riders/{id}/offers/{offerId}/accept` | `RIDER` (self) / `ADMIN` | Atomically accept offer (`409` if expired) |
| `POST` | `/api/riders/{id}/offers/{offerId}/reject` | `RIDER` (self) / `ADMIN` | Reject offer and immediately re-dispatch |
| `POST` | `/api/payments/webhook` | HMAC `X-Signature` | Signed, idempotent payment confirmation |
| `GET` | `/api/orders/{id}/track` | Owner / Assigned Rider / `ADMIN` | Live SSE stream with rider coordinates & ETA |
| `POST` | `/api/support/ask` | `CUSTOMER` (owner) / `ADMIN` | Grounded AI customer support |
| `GET` | `/api/ops/orders/{id}/delay` | `ADMIN` | Operational delay classification |
| `POST` | `/api/eval/actors` | Public (when `ENABLE_EVAL_ENDPOINTS=true`) | Seed riders, restaurants, customers with JWTs |
| `GET` | `/actuator/health` | Public | Service health check |
| `GET` | `/docs` | Public | OpenAPI / Swagger UI |

All errors follow one consistent JSON schema:
```json
{
  "timestamp": "2026-12-21T17:30:00Z",
  "status": 409,
  "error": "CONFLICT",
  "message": "Offer has expired",
  "path": "/api/riders/123/offers/456/accept"
}
```

---

## 11. Authentication Instructions

Include the JWT returned by `/api/auth/register`, `/api/auth/login`, or `/api/eval/actors` in the `Authorization` header:
```http
Authorization: Bearer <jwt-token>
```
For browser `EventSource` SSE clients that cannot set custom headers, `GET /api/orders/{id}/track?token=<jwt-token>` is also supported.

---

## 12. Test Credentials & Generating Evaluation Actors

Demo sign-ins use `customer@tomato.live`, `restaurant@tomato.live`, `rider@tomato.live` and `admin@tomato.live`. Use the credentials supplied separately. For automated evaluation, the actor endpoint returns tokens directly and needs no password. To generate test actors with ready-to-use JWTs and seeded Redis GEO locations (when `ENABLE_EVAL_ENDPOINTS=true`):

```bash
curl -X POST http://localhost:8080/api/eval/actors \
  -H "Content-Type: application/json" \
  -d '{
    "riders": 10,
    "restaurants": 2,
    "customers": 5,
    "near": {"lat": 13.0827, "lng": 80.2707},
    "rider_capacity": 2
  }'
```

---

## 13. Webhook Signature Generation Example

```bash
RAW_BODY='{"id":"evt_001","type":"payment.succeeded","data":{"order_id":"<ORDER_UUID>","amount":250.00}}'
TS=$(date +%s)
SIG=$(printf "%s.%s" "$TS" "$RAW_BODY" | openssl dgst -sha256 -hmac "$PAYMENT_WEBHOOK_SECRET" | awk '{print $2}')

curl -X POST http://localhost:8080/api/payments/webhook \
  -H "Content-Type: application/json" \
  -H "X-Signature: t=${TS},v1=${SIG}" \
  -d "$RAW_BODY"
```

---

## 14. SSE Tracking Example

```bash
curl -N -H "Authorization: Bearer <CUSTOMER_JWT>" \
  http://localhost:8080/api/orders/<ORDER_UUID>/track
```

Sample SSE event:
```text
event:tracking
data:{"order_id":"...","order_status":"PICKED_UP","rider_id":"...","rider_latitude":13.0851,"rider_longitude":80.2742,"eta_seconds":312,"event_timestamp":"2026-12-21T17:40:00Z"}
```

---

## 15. AI Support Explanation

`POST /api/support/ask` enforces customer authentication and order ownership before invoking 5 grounded backend tools:
1. `getOrderStatus(orderId)`
2. `getRiderLocation(orderId)`
3. `getOrderETA(orderId)`
4. `getOrderTimeline(orderId)`
5. `classifyDelayReason(orderId)`

Set `GROQ_API_KEY` on the backend using a [Groq API key](https://console.groq.com/keys). Groq selects tools through native function calls for the authenticated order. The server supplies all factual fields from those tools. Only the question with UUIDs redacted and the tool schemas go to Groq. Do not include personal data in questions. The backend keeps tool output and coordinates local. The response uses `source=llm` for valid model tool selections and `source=deterministic_fallback` for missing credentials, timeouts, quota limits or invalid calls. See [Groq free plan limits](https://console.groq.com/docs/rate-limits). If the LLM provider is unconfigured or unavailable, `SupportService` seamlessly falls back to a deterministic grounded response builder powered by the exact same 5 tools.

---

Both required questions returned `source=llm` on the public deployment. See the [live support checks](PERFORMANCE.md#groq-support-verification).

## 16. Running Automated Tests

```bash
mvn test
```

Unit tests run without external dependencies. `DispatchConcurrencyIntegrationTest` uses Testcontainers (`postgres:16-alpine`, `redis:7-alpine`, `rabbitmq:3.13-alpine`) to simulate **300 orders and 100 riders concurrently** whenever Docker is running.

---

## 17. Running the Load Simulator

Start a dedicated stack with `ENABLE_EVAL_ENDPOINTS=true`. Use a fresh test database and Redis instance. The simulator creates persistent orders and accepts offers, so keep it isolated from other users.

For 300 simultaneous assignments use `--capacity 3`. The saturation case below deliberately has only 200 slots. The simulator never delivers orders to free slots. Its latency starts before sending READY and ends on the acceptance response, including polling and network time. Run the race test with Docker to check database invariants independently. On Docker Desktop installations rejecting the older Testcontainers client API, use `mvn "-Dapi.version=1.44" test` and verify zero skipped tests.


```bash
python scripts/simulator.py --base-url http://localhost:8080 --riders 100 --orders 300 --capacity 2
```

---

## 18. Deployment Instructions (Railway / Render / Fly.io)

To keep API, Worker, PostgreSQL 16, Redis 7, and RabbitMQ running reliably through the evaluation period:

1. **Railway (Recommended — native Postgres, Redis, RabbitMQ, and Dockerfile services)**:
   - Create a Railway project and add managed **PostgreSQL 16**, **Redis 7**, and **RabbitMQ** (using `rabbitmq:3.13-management-alpine` image).
   - Deploy two services from this GitHub repo using `Dockerfile`:
     - `tomato-api` with `SPRING_PROFILES_ACTIVE=api`, `ENABLE_EVAL_ENDPOINTS=true`, the webhook secret supplied in the evaluation brief, and a strong `JWT_SECRET`.
     - `tomato-worker` with `SPRING_PROFILES_ACTIVE=worker` sharing the same `DB_*`, `REDIS_*`, and `RABBITMQ_*` variables.
   - Expose `tomato-api` on port `8080` and verify `GET https://<your-domain>/actuator/health` and `GET https://<your-domain>/docs` in an incognito browser.

---

## 19. Known Limitations

- **ETA Baseline**: Uses Haversine straight-line distance with a configurable urban speed (`25 km/h`), not turn-by-turn road routing or live traffic APIs.
- **Single-City Partitioning**: Redis GEO uses a single city key (`riders:geo:online`); multi-city expansion would shard by `city_id`.
- **Rate Limiter**: Uses a 1-minute Redis fixed window (`INCR` + `EXPIRE`) and fails open if Redis is momentarily unreachable to prioritize availability.

---

## 20. Feature Completion Status

| Requirement | Status |
|---|---|
| M1 Auth, JWT, Roles, Validation, Consistent Errors | Completed |
| M2 Order State Machine & Concurrent Idempotency | Completed |
| M3 Rider Location Ingestion (Redis GEO) & 60s Offline Detection | Completed |
| M4 Async RabbitMQ Dispatch, 30s Offers, Zero Double Assignment | Completed |
| M5 Live SSE Tracking (Redis Pub/Sub) & Haversine ETA | Completed |
| M6 HMAC-SHA256 Signed & Idempotent Payment Webhook | Completed |
| M7 Grounded AI Support (5 Tool Calls) & Delay Classification | Completed |
| Eval Hooks (`/api/eval/actors`, `/api/riders/{id}/offers`, `/docs`) | Completed |
| G1 Concurrency Integration Test (100 Riders / 300 Orders) | Completed |
| G2 Load Simulator (`scripts/simulator.py`) | Completed |
| Bonus: Redis Rate Limiting (HTTP 429) | Completed |
| Bonus: Route-Aware Batching & Surge-Aware Dispatch | Completed |

---

## 21. AI Usage Log

AI-assisted engineering was used to design the canonical PostgreSQL locking protocol, scaffold the Spring Boot 3.4 modular monolith, write Flyway DDL constraints, implement unit/concurrency tests, and draft documentation. Codex integrated Groq tool selection, added mock provider contract tests and removed deployment secrets from examples before publication. Codex also reviewed the evaluation brief, checked the deployed role APIs, optimized dispatch and location reads, updated the simulator and split frontend bundles. Codex added the live delivery demo, recovery and diagnostics, pairwise route scoring, rate limits and verification workflow. The integration test calls dispatch directly with competing workers. It does not measure public HTTP or queue latency.
