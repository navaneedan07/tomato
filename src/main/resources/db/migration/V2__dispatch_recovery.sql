ALTER TABLE orders ADD COLUMN next_dispatch_at timestamptz;
CREATE INDEX idx_waiting_dispatch ON orders (next_dispatch_at, ready_at)
    WHERE status='READY' AND assigned_rider_id IS NULL;
CREATE INDEX idx_dispatch_outbox ON outbox_events(aggregate_id)
    WHERE event_type='ORDER_READY' AND published_at IS NULL;
CREATE INDEX idx_recent_offers ON rider_offers(created_at DESC);
CREATE INDEX idx_recent_payments ON payment_events(received_at DESC);
CREATE INDEX idx_orders_recent ON orders(created_at DESC,id DESC);

CREATE TABLE dispatch_decisions (
    offer_id uuid PRIMARY KEY REFERENCES rider_offers(id),
    order_id uuid NOT NULL REFERENCES orders(id),
    created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    details jsonb NOT NULL
);
CREATE INDEX idx_decision_order ON dispatch_decisions(order_id,created_at DESC);
CREATE INDEX idx_decision_recent ON dispatch_decisions(created_at DESC);

CREATE TABLE delivery_demos (
    id uuid PRIMARY KEY,
    order_id uuid UNIQUE NOT NULL REFERENCES orders(id),
    rider_id uuid UNIQUE NOT NULL REFERENCES riders(id),
    customer_id uuid NOT NULL,
    restaurant_id uuid NOT NULL,
    step int NOT NULL DEFAULT 0,
    due_at timestamptz NOT NULL DEFAULT now(),
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX idx_demo_due ON delivery_demos(due_at) WHERE step >= 0 AND step < 10;
