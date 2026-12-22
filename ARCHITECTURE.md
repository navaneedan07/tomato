# Tomato Live — System Architecture

## 1. High-Level Architecture

```mermaid
flowchart TB
    Client["Clients / Evaluators\n(Customer, Restaurant, Rider, Admin)"]
    Webhook["Payment Provider\n(HMAC-SHA256 Signed)"]

    subgraph Monolith["Modular Monolith (Single JAR, 2 Process Profiles)"]
        API["API Process\n(SPRING_PROFILES_ACTIVE=api)\nREST Controllers + SSE Gateway + Outbox Publisher"]
        Worker["Worker Process\n(SPRING_PROFILES_ACTIVE=worker)\nRabbitMQ Dispatch Consumer + Offer Expiry + Offline Detector"]
    end

    PG[("PostgreSQL 16\nTransactional Source of Truth\n+ Row Locks + Partial Unique Indexes + Outbox")]
    Redis[("Redis 7\nGEO Index + Heartbeat ZSET\n+ Pub/Sub Tracking + Rate Limits")]
    RMQ[["RabbitMQ 3.13\ntomato.dispatch.queue\n+ retry.queue (TTL) + dlq"]]
    LLM["Groq GPT-OSS 20B\n(Optional, Tool-Calling)"]

    Client --> API
    Webhook --> API
    API --> PG
    API --> Redis
    API -- "Publisher Confirms\n(Persistent)" --> RMQ
    RMQ -- "Manual Ack" --> Worker
    Worker --> PG
    Worker --> Redis
    Redis -- "Pub/Sub tomato:tracking:*" --> API
    API -- "SSE /api/orders/{id}/track" --> Client
    API -. "5 Grounded Tools" .-> LLM
```

---

## 2. Module Responsibilities

| Package | Responsibility |
|---|---|
| `com.tomato.config` | Strongly-typed `AppProperties`, RabbitMQ topology, Redis Pub/Sub container, OpenAPI `/docs` |
| `com.tomato.common` | Consistent `ErrorResponse`, `GlobalExceptionHandler`, `CorrelationIdFilter`, `RateLimitFilter` |
| `com.tomato.security` & `auth` | BCrypt, HS256 JWT generation/parsing, stateless filter chain, `/api/auth/register` & `/login` |
| `com.tomato.customer` / `restaurant` / `rider` | Actor profiles, capacity counters, and pessimistic lock queries |
| `com.tomato.order` | Idempotent order creation, `OrderStateMachine`, `OrderStatusHistory`, transactional `OutboxPublisher` |
| `com.tomato.payment` | Raw-body HMAC-SHA256 verification, timestamp tolerance, replay deduplication |
| `com.tomato.location` | Redis GEO + heartbeat ZSET ingestion, stale ping rejection, throttled DB sync, 60s offline detector |
| `com.tomato.dispatch` | RabbitMQ consumer, candidate ranking (distance + bonus batching/surge), atomic capacity reservation |
| `com.tomato.offer` | Rider pending offers API, atomic accept/reject, 1-second offer expiry processor |
| `com.tomato.tracking` | Redis Pub/Sub -> `SseEmitter` fan-out, heartbeats, disconnect cleanup, Haversine ETA |
| `com.tomato.operations` | Rule-based delay classification (`PAYMENT_DELAY`, `RESTAURANT_PREPARATION_DELAY`, `RIDER_UNAVAILABLE`, `DISPATCH_DELAY`, `RIDER_TRAVEL_DELAY`, `UNKNOWN`) |
| `com.tomato.support` | 5 grounded backend tools, OpenAI-compatible tool-calling client, deterministic fallback |
| `com.tomato.evaluation` | Flag-gated `POST /api/eval/actors` seeder |

---

## 3. Database ER Diagram

```mermaid
erDiagram
    users ||--o| customers : "has"
    users ||--o| restaurants : "has"
    users ||--o| riders : "has"
    customers ||--o{ orders : "places"
    restaurants ||--o{ orders : "fulfills"
    riders ||--o{ orders : "assigned_to"
    orders ||--|{ order_items : "contains"
    orders ||--o{ order_status_history : "logs"
    orders ||--o{ order_assignments : "assigned_via"
    riders ||--o{ order_assignments : "accepts"
    orders ||--o{ rider_offers : "offered_via"
    riders ||--o{ rider_offers : "receives"
    orders ||--o{ payment_events : "paid_by"
    customers ||--o{ idempotency_records : "deduplicates"
```

---

## 4. Order State Machine

```mermaid
stateDiagram-v2
    [*] --> PLACED : POST /api/orders (payment=PENDING)
    PLACED --> ACCEPTED : Restaurant/Admin (requires payment=SUCCESS)
    ACCEPTED --> READY : Restaurant/Admin (emits ORDER_READY outbox)
    READY --> PICKED_UP : Assigned Rider/Admin
    PICKED_UP --> DELIVERED : Assigned Rider/Admin (releases rider slot)
    PLACED --> CANCELLED : Customer/Restaurant/Admin
    ACCEPTED --> CANCELLED : Customer/Restaurant/Admin
    READY --> CANCELLED : Customer/Restaurant/Admin (releases slot/offer)
    PICKED_UP --> CANCELLED : Admin only
    DELIVERED --> [*]
    CANCELLED --> [*]
```

---

## 5. How Double Assignment & Capacity Violations Are Prevented

Concurrency correctness is enforced at **two independent layers** (application locking + PostgreSQL constraints) — we never rely on Redis locks or in-memory state for assignment truth:

1. **Canonical Lock Ordering** (prevents deadlocks across parallel dispatch workers, offer acceptances, and expiry sweepers):
   Every mutating transaction acquires row-level `SELECT ... FOR UPDATE` locks in the exact same order:
   1. `orders` row (`OrderRepository.findByIdForUpdate`)
   2. `riders` row (`RiderRepository.findByIdForUpdate`)
   3. `rider_offers` row (`RiderOfferRepository.findByIdForUpdate`)
2. **Capacity Slot Reservation**:
   When a 30-second offer is created, `riders.reserved_offer_count` is incremented inside the locked transaction. Eligibility checks `(active_order_count + reserved_offer_count) < capacity`. Thus, two concurrent dispatch workers can never over-offer a rider beyond capacity.
3. **Atomic Conversion on Acceptance**:
   `POST /api/riders/{id}/offers/{offerId}/accept` locks `Order -> Rider -> Offer`, verifies `offer_status == PENDING`, `now <= expires_at`, and `order.assigned_rider_id == null`, then atomically decrements `reserved_offer_count`, increments `active_order_count`, marks the offer `ACCEPTED`, sets `order.assigned_rider_id`, and inserts an `ACTIVE` `order_assignments` row.
4. **PostgreSQL Structural Invariants (Last Line of Defense)**:
   - `CREATE UNIQUE INDEX uq_order_assignments_active_order ON order_assignments (order_id) WHERE assignment_status = 'ACTIVE';`
   - `CREATE UNIQUE INDEX uq_rider_offers_pending_order ON rider_offers (order_id) WHERE offer_status = 'PENDING';`
   - `CHECK ((active_order_count + reserved_offer_count) <= capacity)`
   - Bounded retry loop on transient `PessimisticLockingFailureException`.

---

## 6. Dispatch & Offer Expiry Sequence

```mermaid
sequenceDiagram
    participant R as Restaurant
    participant API as API Process
    participant PG as PostgreSQL
    participant RMQ as RabbitMQ
    participant W as Worker Process
    participant Redis as Redis GEO
    participant D as Rider

    R->>API: POST /api/orders/{id}/status (READY)
    API->>PG: Update status=READY + Insert OutboxEvent(ORDER_READY)
    API-->>R: 200 OK
    API->>RMQ: OutboxPublisher sends DispatchMessage (persistent, confirm)
    RMQ->>W: Deliver DispatchMessage (manual ack)
    W->>Redis: GEOSEARCH riders:geo:online (5 km)
    W->>PG: Lock Order -> Lock Rider -> reserve slot -> insert RiderOffer (30s TTL)
    W->>RMQ: basicAck
    alt Rider accepts within 30s
        D->>API: POST /api/riders/{id}/offers/{offerId}/accept
        API->>PG: Lock Order -> Rider -> Offer -> ACTIVE assignment
        API->>Redis: PUBLISH tomato:tracking:{orderId}
        API-->>D: 200 OK
    else Offer expires (> 30s)
        W->>PG: OfferExpiryProcessor locks Order -> Rider -> Offer -> EXPIRED, release slot
        W->>RMQ: Re-enqueue DispatchMessage for next rider
        D->>API: Late accept attempt
        API-->>D: 409 Conflict ("Offer has expired")
    end
```

---

## 7. Payment Webhook Sequence

```mermaid
sequenceDiagram
    participant P as Payment Provider
    participant API as API Process
    participant PG as PostgreSQL

    P->>API: POST /api/payments/webhook (raw body + X-Signature)
    API->>API: Parse t & v1, check timestamp tolerance
    API->>API: Constant-time HMAC-SHA256(secret, "t.<raw_body>")
    alt Invalid or stale signature
        API-->>P: 401 Unauthorized
    else Valid signature
        API->>PG: Lock Order + check unique provider_event_id + verify amount
        alt Duplicate event
            API-->>P: 409 Conflict
        else Valid new event
            API->>PG: Insert PaymentEvent + set order.payment_status=SUCCESS
            API-->>P: 200 OK
        end
    end
```

---

## 8. Rider Location Ingestion & SSE Event Flow

- **High-Frequency Writes**: `POST /api/riders/{id}/location` writes to Redis `GEOADD riders:geo:online`, updates `ZADD riders:heartbeats <epochMs>`, and stores `rider:meta:{id}` (`lat`, `lng`, `ts`). Stale pings (`pingTs < lastTs`) are rejected with `409 Conflict`.
- **Write Amplification Control**: PostgreSQL `riders.last_location_at` is updated at most once every 30 seconds per rider (configurable), avoiding 20+ DB writes/sec per 100 riders.
- **Offline Detection**: `RiderOfflineDetector` runs every 5 seconds in the worker, evicts riders with heartbeats older than 60 seconds from Redis GEO/ZSET, and marks them `OFFLINE` in PostgreSQL.
- **Multi-Instance SSE Fan-Out**: Location updates, status transitions, and rider assignments publish JSON `TrackingEvent` payloads to Redis Pub/Sub (`tomato:tracking:{orderId}`). Every API instance subscribes to `tomato:tracking:*` and pushes events to its local `SseEmitter`s, with 15-second heartbeats and automatic disconnect cleanup.

---

## 9. RabbitMQ Topology & Failure Recovery

- **Primary**: `tomato.dispatch.exchange` -> `tomato.dispatch.queue` (durable, persistent delivery, manual ack, dead-lettered to `tomato.dispatch.dlx`).
- **Retry**: `tomato.dispatch.retry.exchange` -> `tomato.dispatch.retry.queue` (2s message TTL dead-lettering back to `tomato.dispatch.exchange`) for bounded radius-expanding retries (5 km -> 10 km -> 15 km -> 20 km).
- **DLQ**: `tomato.dispatch.dlx` -> `tomato.dispatch.dlq` for poison messages that fail processing.
- **Transactional Outbox**: Guarantees no `ORDER_READY` event is lost if RabbitMQ is temporarily unreachable when the HTTP request commits; `OutboxPublisher` retries unpublished rows using `FOR UPDATE SKIP LOCKED`.

---

## 10. Scaling Considerations & Technical Trade-Offs

- **Modular Monolith vs Microservices**: One codebase with `api` and `worker` profiles eliminates distributed-transaction complexity while allowing independent horizontal scaling of HTTP/SSE nodes and dispatch workers.
- **Pessimistic Row Locks vs Redis Distributed Locks**: PostgreSQL `SELECT FOR UPDATE` + partial unique indexes provide strict ACID guarantees even during GC pauses or Redis failovers, at the cost of a few milliseconds per dispatch transaction (easily handling >500 orders/min, far above 50,000 orders/day ≈ 35 orders/min average).
- **Haversine ETA vs Road Routing**: Straight-line Haversine distance at 25 km/h provides sub-millisecond, zero-external-API-cost ETA updates; production road routing (OSRM/Google Maps) can be swapped behind `EtaCalculator`.

## Dispatch performance and walkthrough

1. A worker reads up to 512 nearest GEO members and checks their server heartbeats with one Redis ZMSCORE. A very dense area with 512 ineligible riders can still hide a valid rider outside this shortlist.
2. Exclude previously offered riders, fetch available IDs in one SQL query and load their active routes in one more query when batching is enabled. Sorting touches memory only. A matching pickup and drop-off can reduce the effective distance by up to 500 metres.
3. Two workers can rank the same rider. The transaction locks the order first, rechecks availability of the order, then locks the rider and checks the slot count again. Only then can it increment reservations and insert the pending offer. Partial unique indexes provide a final database constraint.
4. Acceptance, rejection and expiry read only IDs before taking locks in order, rider, offer sequence. This avoids reusing stale entity state from Hibernate. At or past the deadline acceptance returns 409. The expiry task releases the reservation and schedules a new attempt.
5. The location script compares device timestamps and writes coordinates, server heartbeat and metadata atomically on a single Redis instance. The PostgreSQL location update is throttled to 30 seconds. Rider existence and active-order reads still reach PostgreSQL on each ping. Redis Cluster would require colocating the script keys.

The admin overview uses one PostgreSQL statement with three aggregate scans. Redis heartbeat counts are sampled separately. The health check on the sign-in page measures a browser request to the API and does not establish worker health or dispatch latency.
