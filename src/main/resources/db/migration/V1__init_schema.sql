-- Tomato Live Initial Schema (PostgreSQL 16)

CREATE TABLE users (
    id              UUID PRIMARY KEY,
    email           VARCHAR(255) NOT NULL UNIQUE,
    password_hash   VARCHAR(255) NOT NULL,
    role            VARCHAR(32) NOT NULL CHECK (role IN ('CUSTOMER', 'RESTAURANT', 'RIDER', 'ADMIN')),
    enabled         BOOLEAN NOT NULL DEFAULT TRUE,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE customers (
    id              UUID PRIMARY KEY,
    user_id         UUID NOT NULL UNIQUE REFERENCES users(id) ON DELETE CASCADE,
    name            VARCHAR(255) NOT NULL,
    phone           VARCHAR(50),
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE restaurants (
    id              UUID PRIMARY KEY,
    user_id         UUID NOT NULL UNIQUE REFERENCES users(id) ON DELETE CASCADE,
    name            VARCHAR(255) NOT NULL,
    latitude        DOUBLE PRECISION NOT NULL CHECK (latitude >= -90 AND latitude <= 90),
    longitude       DOUBLE PRECISION NOT NULL CHECK (longitude >= -180 AND longitude <= 180),
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE riders (
    id                      UUID PRIMARY KEY,
    user_id                 UUID NOT NULL UNIQUE REFERENCES users(id) ON DELETE CASCADE,
    name                    VARCHAR(255) NOT NULL,
    capacity                INTEGER NOT NULL DEFAULT 2 CHECK (capacity >= 1),
    active_order_count      INTEGER NOT NULL DEFAULT 0 CHECK (active_order_count >= 0),
    reserved_offer_count    INTEGER NOT NULL DEFAULT 0 CHECK (reserved_offer_count >= 0),
    availability_status     VARCHAR(32) NOT NULL DEFAULT 'OFFLINE' CHECK (availability_status IN ('ONLINE', 'OFFLINE', 'BUSY')),
    last_location_at        TIMESTAMPTZ,
    created_at              TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_rider_capacity_bound CHECK ((active_order_count + reserved_offer_count) <= capacity)
);

CREATE INDEX idx_riders_availability ON riders (availability_status);
CREATE INDEX idx_riders_last_location ON riders (last_location_at);

CREATE TABLE orders (
    id                  UUID PRIMARY KEY,
    customer_id         UUID NOT NULL REFERENCES customers(id),
    restaurant_id       UUID NOT NULL REFERENCES restaurants(id),
    status              VARCHAR(32) NOT NULL CHECK (status IN ('PLACED', 'ACCEPTED', 'READY', 'PICKED_UP', 'DELIVERED', 'CANCELLED')),
    payment_status      VARCHAR(32) NOT NULL DEFAULT 'PENDING' CHECK (payment_status IN ('PENDING', 'SUCCESS', 'FAILED')),
    total               NUMERIC(12, 2) NOT NULL CHECK (total >= 0),
    pickup_latitude     DOUBLE PRECISION NOT NULL CHECK (pickup_latitude >= -90 AND pickup_latitude <= 90),
    pickup_longitude    DOUBLE PRECISION NOT NULL CHECK (pickup_longitude >= -180 AND pickup_longitude <= 180),
    delivery_latitude   DOUBLE PRECISION NOT NULL CHECK (delivery_latitude >= -90 AND delivery_latitude <= 90),
    delivery_longitude  DOUBLE PRECISION NOT NULL CHECK (delivery_longitude >= -180 AND delivery_longitude <= 180),
    assigned_rider_id   UUID REFERENCES riders(id),
    created_at          TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at          TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    ready_at            TIMESTAMPTZ,
    delivered_at        TIMESTAMPTZ
);

CREATE INDEX idx_orders_customer_created ON orders (customer_id, created_at DESC);
CREATE INDEX idx_orders_restaurant_status ON orders (restaurant_id, status);
CREATE INDEX idx_orders_status ON orders (status);
CREATE INDEX idx_orders_assigned_rider ON orders (assigned_rider_id) WHERE assigned_rider_id IS NOT NULL;

CREATE TABLE order_items (
    id              UUID PRIMARY KEY,
    order_id        UUID NOT NULL REFERENCES orders(id) ON DELETE CASCADE,
    name            VARCHAR(255) NOT NULL,
    quantity        INTEGER NOT NULL CHECK (quantity > 0),
    unit_price      NUMERIC(12, 2) NOT NULL CHECK (unit_price >= 0)
);

CREATE INDEX idx_order_items_order_id ON order_items (order_id);

CREATE TABLE order_assignments (
    id                  UUID PRIMARY KEY,
    order_id            UUID NOT NULL REFERENCES orders(id),
    rider_id            UUID NOT NULL REFERENCES riders(id),
    assigned_at         TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    released_at         TIMESTAMPTZ,
    assignment_status   VARCHAR(32) NOT NULL CHECK (assignment_status IN ('ACTIVE', 'COMPLETED', 'RELEASED'))
);

-- Critical DB invariant: at most one ACTIVE assignment per order
CREATE UNIQUE INDEX uq_order_assignments_active_order
    ON order_assignments (order_id)
    WHERE assignment_status = 'ACTIVE';

CREATE INDEX idx_order_assignments_rider_status ON order_assignments (rider_id, assignment_status);

CREATE TABLE rider_offers (
    id              UUID PRIMARY KEY,
    order_id        UUID NOT NULL REFERENCES orders(id),
    rider_id        UUID NOT NULL REFERENCES riders(id),
    offer_status    VARCHAR(32) NOT NULL CHECK (offer_status IN ('PENDING', 'ACCEPTED', 'REJECTED', 'EXPIRED', 'CANCELLED')),
    expires_at      TIMESTAMPTZ NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    responded_at    TIMESTAMPTZ
);

-- Critical DB invariant: at most one PENDING offer per order
CREATE UNIQUE INDEX uq_rider_offers_pending_order
    ON rider_offers (order_id)
    WHERE offer_status = 'PENDING';

CREATE INDEX idx_rider_offers_rider_status ON rider_offers (rider_id, offer_status);
CREATE INDEX idx_rider_offers_expiry ON rider_offers (expires_at) WHERE offer_status = 'PENDING';
CREATE INDEX idx_rider_offers_order_id ON rider_offers (order_id);

CREATE TABLE payment_events (
    id                  UUID PRIMARY KEY,
    provider_event_id   VARCHAR(255) NOT NULL UNIQUE,
    order_id            UUID NOT NULL REFERENCES orders(id),
    event_type          VARCHAR(64) NOT NULL,
    amount              NUMERIC(12, 2) NOT NULL CHECK (amount >= 0),
    processing_status   VARCHAR(32) NOT NULL CHECK (processing_status IN ('PROCESSED', 'REJECTED', 'FAILED')),
    received_at         TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_payment_events_order_id ON payment_events (order_id);

CREATE TABLE idempotency_records (
    id                  UUID PRIMARY KEY,
    idempotency_key     VARCHAR(255) NOT NULL,
    customer_id         UUID NOT NULL REFERENCES customers(id),
    request_hash        VARCHAR(128) NOT NULL,
    response_snapshot   TEXT NOT NULL,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_idempotency_customer_key UNIQUE (customer_id, idempotency_key)
);

CREATE TABLE outbox_events (
    id              UUID PRIMARY KEY,
    aggregate_type  VARCHAR(64) NOT NULL,
    aggregate_id    UUID NOT NULL,
    event_type      VARCHAR(64) NOT NULL,
    payload         TEXT NOT NULL,
    published_at    TIMESTAMPTZ,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_outbox_unpublished ON outbox_events (created_at) WHERE published_at IS NULL;

CREATE TABLE order_status_history (
    id              UUID PRIMARY KEY,
    order_id        UUID NOT NULL REFERENCES orders(id) ON DELETE CASCADE,
    previous_status VARCHAR(32),
    new_status      VARCHAR(32) NOT NULL,
    changed_by      VARCHAR(255) NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_order_status_history_order ON order_status_history (order_id, created_at);
