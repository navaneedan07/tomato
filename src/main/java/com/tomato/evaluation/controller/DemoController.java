package com.tomato.evaluation.controller;

import com.tomato.auth.entity.UserRole;
import com.tomato.common.exception.ConflictException;
import com.tomato.common.exception.ResourceNotFoundException;
import com.tomato.evaluation.dto.EvalActorsRequest;
import com.tomato.evaluation.service.EvalService;
import com.tomato.order.dto.CreateOrderRequest;
import com.tomato.order.service.OrderService;
import com.tomato.security.UserPrincipal;
import com.tomato.tracking.service.TrackingSseService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/demo")
@ConditionalOnProperty(name = "tomato.eval.enabled", havingValue = "true")
public class DemoController {
    private final EvalService actors;
    private final OrderService orders;
    private final TrackingSseService tracking;
    private final JdbcTemplate db;

    public DemoController(EvalService actors, OrderService orders, TrackingSseService tracking, JdbcTemplate db) {
        this.actors = actors;
        this.orders = orders;
        this.tracking = tracking;
        this.db = db;
    }

    @PostMapping("/start")
    @Transactional
    public Map<String,UUID> start() {
        // Serialise the global quota check across API instances.
        db.queryForList("select pg_advisory_xact_lock(980276)");
        if (db.queryForObject("select count(*) from delivery_demos where created_at > now()-interval '1 hour'", Integer.class) >= 60) {
            throw new ConflictException("Demo limit reached. Please try again later.");
        }
        var batch = actors.createActors(new EvalActorsRequest(1,1,1,
                new EvalActorsRequest.Coordinates(13.0827,80.2707),1));
        var customer = batch.customers().getFirst().id();
        var kitchen = batch.restaurants().getFirst().id();
        var rider = batch.riders().getFirst().id();
        UUID run = UUID.randomUUID();
        var item = new CreateOrderRequest.OrderItemRequest("Demo dosa",1,new BigDecimal("125.00"));
        var order = orders.createOrder(new CreateOrderRequest(kitchen,List.of(item),13.095,80.283),
                "demo-" + run, principal(customer)).response();
        db.update("""
                insert into delivery_demos(id,order_id,rider_id,customer_id,restaurant_id,due_at)
                values(?,?,?,?,?,now()+interval '2 seconds')
                """, run,order.id(),rider,customer,kitchen);
        return Map.of("id",run);
    }

    private UserPrincipal principal(UUID id) {
        return new UserPrincipal(id,id,"simulation@tomato.local",UserRole.CUSTOMER);
    }

    @GetMapping("/{run}")
    public Map<String,Object> state(@PathVariable UUID run) {
        return db.queryForList("""
                select d.step,o.status,o.payment_status,o.assigned_rider_id is not null as assigned,
                    o.pickup_latitude,o.pickup_longitude,o.delivery_latitude,o.delivery_longitude,
                    (select count(*) from rider_offers where order_id=o.id) as offers
                from delivery_demos d join orders o on o.id=d.order_id
                where d.id=? and d.created_at > now()-interval '10 minutes'
                """,run).stream().findFirst().orElseThrow(() -> new ResourceNotFoundException("Demo expired"));
    }

    @GetMapping(value="/{run}/track", produces=MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(@PathVariable UUID run) {
        var row = db.queryForList("""
                select order_id,customer_id from delivery_demos where id=?
                and created_at > now()-interval '10 minutes'
                """,run).stream().findFirst().orElseThrow(() -> new ResourceNotFoundException("Demo expired"));
        return tracking.subscribe((UUID) row.get("order_id"), principal((UUID) row.get("customer_id")));
    }
}
