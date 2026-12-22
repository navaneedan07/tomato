# Tomato Live — Frontend Integration Specification

This document maps every screen in the React/TypeScript frontend (`frontend/`) to the exact Spring Boot backend API contracts, authentication rules, SSE event formats, and known limitations. Zero endpoints or metrics are fabricated.

---

## 1. Base URL & Authentication

- **Environment Variable**: `VITE_API_BASE_URL` (defaults to `http://localhost:8080`, or empty string `""` behind Nginx reverse proxy in Docker Compose).
- **Auth Mechanism**: Bearer JWT returned by `POST /api/auth/login` or `POST /api/auth/register`.
  - Sent via `Authorization: Bearer <token>` on all Axios requests.
  - Sent via `?token=<token>` query parameter on `EventSource` SSE connections (`GET /api/orders/{id}/track?token=...`), which the backend `JwtAuthenticationFilter` explicitly supports.
- **Session Expiration**: Any `401 Unauthorized` response clears the stored session and redirects to `/login?expired=true`.
- **CORS**: Configured in `SecurityConfig` via `CORS_ALLOWED_ORIGINS` (allows `Authorization`, `Content-Type`, `Idempotency-Key`, `X-Signature`, `X-Correlation-Id`).

---

## 2. Screen-to-Endpoint Mapping

### A. Authentication (`/login`, `/register`)
| Action | Endpoint | Request | Response |
|---|---|---|---|
| Sign In | `POST /api/auth/login` | `{ email, password }` | `{ token, tokenType, expiresInSeconds, userId, actorId, email, role }` |
| Register | `POST /api/auth/register` | `{ email, password, role, name, phone?, latitude?, longitude?, capacity? }` | Same `AuthResponse` |

### B. Customer Application (`/customer`, `/customer/orders/:id`, `/customer/orders/:id/track`, `/customer/support`)
| Screen / Feature | Endpoint | Auth / Role | Notes |
|---|---|---|---|
| Restaurant Picker | `GET /api/restaurants` | Authenticated | Returns real `[{ id, name, latitude, longitude }]` |
| Place Order | `POST /api/orders` | `CUSTOMER` | Sends `Idempotency-Key` header; server computes `total` |
| Order History & Active Order | `GET /api/orders` | `CUSTOMER` | Scoped server-side to authenticated customer |
| Order Details | `GET /api/orders/{id}` | `CUSTOMER` (owner) | Returns `OrderResponse` including `items`, `status`, `payment_status`, `total` |
| Order Timeline | `GET /api/orders/{id}/timeline` | `CUSTOMER` (owner) | Chronological `order_status_history` rows |
| Cancel Order | `POST /api/orders/{id}/status` | `CUSTOMER` (owner) | `{ status: "CANCELLED" }` — allowed only before `PICKED_UP` |
| Live Tracking (SSE) | `GET /api/orders/{id}/track?token=...` | `CUSTOMER` (owner) | `EventSource` receiving `tracking` and `heartbeat` events |
| Grounded AI Support | `POST /api/support/ask` | `CUSTOMER` (owner) | `{ orderId, question }` -> `{ answer, tools_called, delay_classification, grounded, source }` |

### C. Restaurant Dashboard (`/restaurant`, `/restaurant/orders`, `/restaurant/kitchen`, `/restaurant/history`, `/restaurant/settings`)
| Screen / Feature | Endpoint | Auth / Role | Notes |
|---|---|---|---|
| Overview & Order List & Kitchen Board | `GET /api/orders` | `RESTAURANT` | Scoped server-side to authenticated restaurant |
| Kitchen Columns | Mapped directly to backend `OrderStatus`: `NEW` = `PLACED`, `PREPARING` = `ACCEPTED`, `READY` = `READY` | `RESTAURANT` | No synthetic frontend states |
| Transition Order | `POST /api/orders/{id}/status` | `RESTAURANT` (owner) | `ACCEPTED` (requires `payment_status == SUCCESS`), `READY`, or `CANCELLED` |

### D. Rider Mobile Application (`/rider`)
| Screen / Feature | Endpoint | Auth / Role | Notes |
|---|---|---|---|
| Capacity & Live Status | `GET /api/riders/{id}/profile` | `RIDER` (self) | Real `capacity`, `active_order_count`, `reserved_offer_count`, `online`, `latitude`, `longitude` |
| Pending Offers | `GET /api/riders/{id}/offers` | `RIDER` (self) | Returns `{ offers: [{ offer_id, order_id, expires_at }] }` |
| Accept Offer | `POST /api/riders/{id}/offers/{offerId}/accept` | `RIDER` (self) | Handles `409 Conflict` on expiry/race |
| Reject Offer | `POST /api/riders/{id}/offers/{offerId}/reject` | `RIDER` (self) | Releases slot & triggers re-dispatch |
| Location Ping (5s interval) | `POST /api/riders/{id}/location` | `RIDER` (self) | `{ latitude, longitude, timestamp }` via browser Geolocation API |
| Active Deliveries | `GET /api/orders` | `RIDER` | Scoped to assigned rider; transitions `READY -> PICKED_UP -> DELIVERED` |

### E. Operations / Admin Dashboard (`/admin`, `/admin/dispatch`, `/admin/orders`, `/admin/riders`, `/admin/payments`, `/admin/analytics`, `/admin/ai-ops`, `/admin/settings`)
| Screen / Feature | Endpoint | Auth / Role | Notes |
|---|---|---|---|
| Overview Metrics | `GET /api/ops/overview` | `ADMIN` | Real counts for orders, riders, and offers |
| Live Dispatch Map & Riders Table | `GET /api/ops/riders` + `GET /api/orders` | `ADMIN` | Real Redis coordinates & DB order coordinates |
| Dispatch Monitor | `GET /api/ops/offers` | `ADMIN` | Real offers with server `expires_at` countdown |
| Verified Payments | `GET /api/ops/payments` | `ADMIN` | Real `payment_events` records |
| AI Delay Classification | `GET /api/ops/orders/{id}/delay` | `ADMIN` | Real rule-based delay classification + evidence |

---

## 3. SSE Event Format (`GET /api/orders/{id}/track`)

- **Event `tracking`**:
  ```json
  {
    "order_id": "uuid",
    "order_status": "PICKED_UP",
    "rider_id": "uuid-or-null",
    "rider_latitude": 13.0851,
    "rider_longitude": 80.2742,
    "eta_seconds": 312,
    "event_timestamp": "2026-12-21T17:40:00Z"
  }
  ```
- **Event `heartbeat`**:
  ```json
  {
    "timestamp": "2026-12-21T17:40:15Z"
  }
  ```

---

## 4. Known Backend Limitations (Transparently Handled in UI)

1. **ETA is a Haversine Baseline**: Computed server-side at `25 km/h` straight-line distance (`EtaCalculator`); UI labels it clearly as an estimated baseline and never computes a fake ETA in the browser.
2. **Payment Execution**: Customer payment confirmation happens via the signed payment provider webhook (`POST /api/payments/webhook`). The frontend displays real `payment_status` (`PENDING` / `SUCCESS` / `FAILED`) and never fabricates payment success.
3. **AI Support Fallback**: When `GROQ_API_KEY` is unset on the backend, `POST /api/support/ask` returns `source: "deterministic_fallback"` using the relevant database tools. The UI displays both the grounded answer and its actual source badge.
