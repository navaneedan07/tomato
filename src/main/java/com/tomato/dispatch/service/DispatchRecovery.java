package com.tomato.dispatch.service;

import com.tomato.config.AppProperties;
import com.tomato.dispatch.dto.DispatchMessage;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/** Commit the next dispatch request alongside the state that requires it. */
@Service
public class DispatchRecovery {
    private final JdbcTemplate db;
    private final AppProperties properties;

    public DispatchRecovery(JdbcTemplate db, AppProperties properties) {
        this.db = db;
        this.properties = properties;
    }

    @Transactional
    public void enqueue(DispatchMessage msg) {
        db.update("""
            INSERT INTO outbox_events(id, aggregate_type, aggregate_id, event_type, payload, created_at)
            SELECT gen_random_uuid(), 'ORDER', id, 'ORDER_READY',
                   json_build_object('orderId',id,'attempt',?::integer,'radiusKm',?::float8)::text, now()
            FROM orders WHERE id=? AND status='READY' AND assigned_rider_id IS NULL
            AND NOT EXISTS (SELECT 1 FROM outbox_events e WHERE e.aggregate_id=orders.id
                            AND e.event_type='ORDER_READY' AND e.published_at IS NULL)
            """, msg.attempt(), msg.radiusKm(), msg.orderId());
        db.update("UPDATE orders SET next_dispatch_at=now()+interval '12 seconds' WHERE id=?", msg.orderId());
    }

    @Scheduled(fixedDelay = 2000)
    @Transactional
    public void recover() {
        if (properties.getDispatch().isWorkerEnabled()) recoverDue();
    }

    // A crash after broker acknowledgement cannot strand a READY order.
    @Transactional
    public int recoverDue() {
        return db.update("""
            WITH due AS (
                SELECT id FROM orders o WHERE status='READY' AND assigned_rider_id IS NULL
                AND coalesce(next_dispatch_at, ready_at + interval '12 seconds') <= now()
                AND NOT EXISTS (SELECT 1 FROM rider_offers f WHERE f.order_id=o.id AND f.offer_status='PENDING')
                AND NOT EXISTS (SELECT 1 FROM outbox_events e WHERE e.aggregate_id=o.id
                                AND e.event_type='ORDER_READY' AND e.published_at IS NULL)
                ORDER BY coalesce(next_dispatch_at, ready_at + interval '12 seconds'), ready_at
                LIMIT 50 FOR UPDATE SKIP LOCKED
            ), claimed AS (
                UPDATE orders SET next_dispatch_at=now()+interval '6 seconds'
                WHERE id IN (SELECT id FROM due) RETURNING id,ready_at
            )
            INSERT INTO outbox_events(id,aggregate_type,aggregate_id,event_type,payload,created_at)
            SELECT gen_random_uuid(),'ORDER',id,'ORDER_READY',
                json_build_object('orderId',id,'attempt',?::integer,'radiusKm',?::float8)::text, clock_timestamp()
            FROM claimed ORDER BY ready_at
            """, properties.getDispatch().getMaxRetries(), properties.getDispatch().getMaxRadiusKm());
    }
}
