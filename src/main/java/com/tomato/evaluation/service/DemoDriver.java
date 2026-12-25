package com.tomato.evaluation.service;

import com.tomato.auth.entity.UserRole;
import com.tomato.config.AppProperties;
import com.tomato.location.dto.LocationUpdateRequest;
import com.tomato.location.service.LocationService;
import com.tomato.offer.service.OfferService;
import com.tomato.order.entity.OrderStatus;
import com.tomato.order.state.OrderStateMachine;
import com.tomato.payment.service.PaymentWebhookService;
import com.tomato.security.UserPrincipal;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;

/** Only server-generated demo rows enter this state machine. Real dispatch stays asynchronous. */
@Component
public class DemoDriver {
    private final JdbcTemplate db;
    private final AppProperties config;
    private final OrderStateMachine orders;
    private final PaymentWebhookService payments;
    private final OfferService offers;
    private final LocationService locations;
    private final TransactionTemplate tx;

    public DemoDriver(JdbcTemplate db, AppProperties config, OrderStateMachine orders,
                      PaymentWebhookService payments, OfferService offers, LocationService locations,
                      PlatformTransactionManager manager) {
        this.db=db;
        this.config=config;
        this.orders=orders;
        this.payments=payments;
        this.offers=offers;
        this.locations=locations;
        tx=new TransactionTemplate(manager);
    }

    @Scheduled(fixedDelay=1000)
    public void tick() {
        if (config.getDispatch().isWorkerEnabled()) runDue();
    }

    public void runDue() {
        for (UUID run : db.queryForList("""
                select id from delivery_demos where step between 0 and 9 and due_at<=now()
                order by due_at limit 8
                """, UUID.class)) {
            try {
                tx.executeWithoutResult(status -> advance(run));
            } catch (RuntimeException ex) {
                org.slf4j.LoggerFactory.getLogger(DemoDriver.class).warn("Demo {} retry: {}", run, ex.getClass().getSimpleName());
                db.update("update delivery_demos set due_at=now()+interval '4 seconds' where id=?",run);
            }
        }
    }

    private void advance(UUID run) {
        var rows = db.queryForList("""
                select d.*,o.status,o.total,o.pickup_latitude,o.pickup_longitude,o.delivery_latitude,o.delivery_longitude,
                       d.created_at < now()-interval '120 seconds' as timed_out
                from delivery_demos d join orders o on o.id=d.order_id
                where d.id=? and d.step between 0 and 9 and d.due_at<=now() for update of d skip locked
                """,run);
        if (rows.isEmpty()) return;
        var row=rows.getFirst();
        UUID order=(UUID) row.get("order_id"), rider=(UUID) row.get("rider_id"), kitchen=(UUID) row.get("restaurant_id");
        var courier=new UserPrincipal(rider,rider,"demo@tomato.local",UserRole.RIDER);
        var restaurant=new UserPrincipal(kitchen,kitchen,"demo@tomato.local",UserRole.RESTAURANT);
        int step=(int) row.get("step");
        if ("CANCELLED".equals(row.get("status")) || "DELIVERED".equals(row.get("status"))) {
            db.update("update delivery_demos set step=-1 where id=?",run);
            return;
        }
        if ((boolean) row.get("timed_out") && step < 5) {
            orders.transition(order,OrderStatus.CANCELLED,restaurant);
            db.update("update delivery_demos set step=-1 where id=?",run);
            return;
        }
        switch (step) {
            case 0 -> {
                String raw = """
                        {"id":"demo-%s","type":"payment.succeeded","data":{"order_id":"%s","amount":%s}}
                        """.formatted(run,order,row.get("total"));
                long time=Instant.now().getEpochSecond();
                String sig=PaymentWebhookService.computeHmacSha256Hex(config.getPayment().getWebhookSecret(),time+"."+raw);
                payments.processWebhook(raw.getBytes(StandardCharsets.UTF_8),"t="+time+",v1="+sig);
            }
            case 1 -> orders.transition(order,OrderStatus.ACCEPTED,restaurant);
            case 2 -> orders.transition(order,OrderStatus.READY,restaurant);
            case 3 -> {
                var pending=offers.getPendingOffers(rider,courier).offers().stream()
                        .filter(f -> order.equals(f.orderId())).findFirst();
                if (pending.isEmpty()) {
                    locations.ingestLocation(rider,new LocationUpdateRequest(13.0827,80.2707,null),courier);
                    return;
                }
                offers.acceptOffer(rider,pending.get().offerId(),courier);
            }
            case 9 -> orders.transition(order,OrderStatus.DELIVERED,courier);
            default -> {
                if (step == 4) orders.transition(order,OrderStatus.PICKED_UP,courier);
                double ratio=(step-4)/4.0;
                double lat=(double)row.get("pickup_latitude"), lng=(double)row.get("pickup_longitude");
                locations.ingestLocation(rider, new LocationUpdateRequest(
                        lat+ratio*((double)row.get("delivery_latitude")-lat),
                        lng+ratio*((double)row.get("delivery_longitude")-lng),null),courier);
            }
        }
        db.update("update delivery_demos set step=step+1,due_at=now()+interval '2 seconds' where id=?",run);
    }
}
