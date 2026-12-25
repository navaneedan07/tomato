package com.tomato.operations.controller;

import com.tomato.config.RabbitMqConfig;
import com.tomato.tracking.service.TrackingSseService;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/ops")
public class ReliabilityController {
    private final JdbcTemplate db;
    private final RabbitTemplate broker;
    private final TrackingSseService streams;
    private final MeterRegistry meters;

    public ReliabilityController(JdbcTemplate db, RabbitTemplate broker, TrackingSseService streams, MeterRegistry meters) {
        this.db = db;
        this.broker = broker;
        this.streams = streams;
        this.meters = meters;
    }

    @GetMapping("/reliability")
    public Map<String,Object> metrics() {
        var data = new LinkedHashMap<>(db.queryForMap("""
            WITH recent AS (
                SELECT f.offer_status, extract(epoch from f.responded_at-o.ready_at) AS seconds
                FROM rider_offers f JOIN orders o ON f.order_id=o.id
                WHERE f.created_at >= now()-interval '1 hour'
            )
            SELECT count(*) AS offers, count(*) FILTER (WHERE offer_status='EXPIRED') AS expired,
                count(*) FILTER (WHERE offer_status='ACCEPTED') AS accepted,
                percentile_cont(0.50) WITHIN GROUP (ORDER BY seconds) FILTER (WHERE offer_status='ACCEPTED') AS p50,
                percentile_cont(0.95) WITHIN GROUP (ORDER BY seconds) FILTER (WHERE offer_status='ACCEPTED') AS p95,
                percentile_cont(0.99) WITHIN GROUP (ORDER BY seconds) FILTER (WHERE offer_status='ACCEPTED') AS p99,
                (SELECT count(*) FROM rider_offers WHERE offer_status='PENDING') AS pending,
                (SELECT coalesce(extract(epoch from now()-min(ready_at)),0) FROM orders
                 WHERE status='READY' AND assigned_rider_id IS NULL) AS oldest,
                (SELECT coalesce(extract(epoch from now()-min(created_at)),0) FROM outbox_events
                 WHERE published_at IS NULL) AS lag,
                (SELECT count(*) FROM riders WHERE active_order_count+reserved_offer_count>capacity) AS over_capacity,
                (SELECT count(*) FROM (SELECT order_id FROM order_assignments WHERE assignment_status='ACTIVE'
                 GROUP BY order_id HAVING count(*)>1) duplicates) AS duplicates
            FROM recent
            """));
        try {
            data.put("queued", broker.execute(ch -> ch.messageCount(RabbitMqConfig.DISPATCH_QUEUE)));
        } catch (RuntimeException unavailable) {
            data.put("queued", null);
        }
        data.put("streams", streams.activeCount());
        data.put("fallback", meters.counter("tomato.support.answers","source","fallback").count());
        data.put("llm", meters.counter("tomato.support.answers","source","llm").count());
        var zones = db.queryForList("""
            SELECT floor(pickup_latitude*20)::int AS x,floor(pickup_longitude*20)::int AS y,
                   count(*) AS waiting,extract(epoch from now()-min(ready_at)) AS oldest
            FROM orders o WHERE status='READY' AND assigned_rider_id IS NULL
            AND NOT EXISTS (SELECT 1 FROM rider_offers f WHERE f.order_id=o.id AND f.offer_status='PENDING')
            GROUP BY 1,2 ORDER BY waiting DESC LIMIT 20
            """);
        data.put("zones",zones);
        return data;
    }

    @GetMapping("/decisions")
    public List<Map<String,Object>> decisions(@RequestParam(required=false) UUID orderId) {
        String sql = """
                SELECT d.order_id,f.rider_id,f.offer_status,d.created_at,d.details::text AS details
                FROM dispatch_decisions d JOIN rider_offers f ON f.id=d.offer_id
                """;
        String recent = " ORDER BY d.created_at DESC LIMIT 40";
        return orderId == null ? db.queryForList(sql+recent)
                : db.queryForList(sql+" WHERE d.order_id=?"+recent,orderId);
    }
}
