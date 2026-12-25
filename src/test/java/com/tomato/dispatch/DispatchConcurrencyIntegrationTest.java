package com.tomato.dispatch;

import com.tomato.auth.entity.UserRole;
import com.tomato.common.exception.ConflictException;
import com.tomato.dispatch.dto.DispatchMessage;
import com.tomato.dispatch.entity.AssignmentStatus;
import com.tomato.dispatch.repository.OrderAssignmentRepository;
import com.tomato.dispatch.service.DispatchEngineService;
import com.tomato.evaluation.dto.EvalActorsRequest;
import com.tomato.evaluation.dto.EvalActorsResponse;
import com.tomato.evaluation.service.EvalService;
import com.tomato.offer.dto.RiderOffersResponse;
import com.tomato.offer.entity.OfferStatus;
import com.tomato.offer.entity.RiderOffer;
import com.tomato.offer.repository.RiderOfferRepository;
import com.tomato.offer.service.OfferService;
import com.tomato.order.dto.CreateOrderRequest;
import com.tomato.order.dto.OrderResponse;
import com.tomato.order.entity.Order;
import com.tomato.order.entity.OrderStatus;
import com.tomato.order.entity.PaymentStatus;
import com.tomato.order.repository.OrderRepository;
import com.tomato.order.service.OrderService;
import com.tomato.order.state.OrderStateMachine;
import com.tomato.payment.service.PaymentWebhookService;
import com.tomato.rider.entity.Rider;
import com.tomato.rider.repository.RiderRepository;
import com.tomato.security.UserPrincipal;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Critical Concurrency Integration Test:
 * Simulates 100 riders (capacity 2) and 300 orders dispatched concurrently
 * against real PostgreSQL 16, Redis 7, and RabbitMQ via Testcontainers.
 */
@SpringBootTest(properties = {
        "tomato.eval.enabled=true",
        "tomato.dispatch.worker-enabled=false",
        "tomato.rate-limit.enabled=false"
})
@Testcontainers(disabledWithoutDocker = true)
class DispatchConcurrencyIntegrationTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("tomato_test")
            .withUsername("tomato")
            .withPassword("tomato");

    @Container
    static GenericContainer<?> redis = new GenericContainer<>("redis:7-alpine")
            .withExposedPorts(6379);

    @Container
    static RabbitMQContainer rabbitmq = new RabbitMQContainer("rabbitmq:3.13-alpine")
            .withStartupTimeout(java.time.Duration.ofMinutes(3));

    private static final String SIGNING_KEY = UUID.randomUUID().toString();

    @DynamicPropertySource
    static void registerProps(DynamicPropertyRegistry registry) {
        registry.add("JWT_SECRET", () -> SIGNING_KEY);
        registry.add("PAYMENT_WEBHOOK_SECRET", () -> SIGNING_KEY);
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("spring.data.redis.host", redis::getHost);
        registry.add("spring.data.redis.port", () -> redis.getMappedPort(6379));
        registry.add("spring.rabbitmq.host", rabbitmq::getHost);
        registry.add("spring.rabbitmq.port", rabbitmq::getAmqpPort);
        registry.add("spring.rabbitmq.username", rabbitmq::getAdminUsername);
        registry.add("spring.rabbitmq.password", rabbitmq::getAdminPassword);
    }

    @Autowired private com.tomato.operations.controller.OperationsController operations;
    @Autowired private com.tomato.location.service.LocationService locations;
    @Autowired private org.springframework.jdbc.core.JdbcTemplate jdbc;
    @Autowired private com.tomato.dispatch.service.DispatchRecovery recovery;
    @Autowired private com.tomato.operations.controller.ReliabilityController reliability;
    @Autowired private com.tomato.offer.service.OfferExpiryProcessor expiry;
    @Autowired private com.tomato.evaluation.controller.DemoController demo;
    @Autowired private com.tomato.evaluation.service.DemoDriver driver;
    @Autowired private EvalService evalService;
    @Autowired private OrderService orderService;
    @Autowired private OrderStateMachine stateMachine;
    @Autowired private PaymentWebhookService paymentWebhookService;
    @Autowired private DispatchEngineService dispatchEngineService;
    @Autowired private OfferService offerService;
    @Autowired private OrderRepository orderRepository;
    @Autowired private RiderRepository riderRepository;
    @Autowired private OrderAssignmentRepository assignmentRepository;
    @Autowired private RiderOfferRepository offerRepository;

    @Test
    void concurrentDispatch300OrdersAnd100RidersHasZeroDoubleAssignmentsAndZeroCapacityViolations() throws Exception {
        // 1. Seed 100 riders (capacity 2 = 200 total slots), 10 restaurants, 50 customers
        EvalActorsResponse actors = evalService.createActors(new EvalActorsRequest(
                100, 10, 50, new EvalActorsRequest.Coordinates(13.0827, 80.2707), 2));

        assertThat(actors.riders()).hasSize(100);
        assertThat(actors.restaurants()).hasSize(10);
        assertThat(actors.customers()).hasSize(50);

        // 2. Test concurrent idempotency on order creation (10 parallel identical requests -> 1 order)
        UUID firstCustomerId = actors.customers().get(0).id();
        UUID firstRestaurantId = actors.restaurants().get(0).id();
        UserPrincipal customerPrincipal = new UserPrincipal(UUID.randomUUID(), firstCustomerId, "c0@t.local", UserRole.CUSTOMER);
        CreateOrderRequest idemReq = new CreateOrderRequest(
                firstRestaurantId,
                List.of(new CreateOrderRequest.OrderItemRequest("Dosa", 2, new BigDecimal("125.00"))),
                13.0900, 80.2800
        );

        ExecutorService pool = Executors.newFixedThreadPool(16);
        try {
            List<Callable<UUID>> idemCalls = new ArrayList<>();
            for (int i = 0; i < 10; i++) {
                idemCalls.add(() -> orderService.createOrder(idemReq, "idem-race-key-1", customerPrincipal).response().id());
            }
            List<Future<UUID>> idemResults = pool.invokeAll(idemCalls);
            UUID expectedOrderId = idemResults.get(0).get();
            for (Future<UUID> f : idemResults) {
                assertThat(f.get()).isEqualTo(expectedOrderId);
            }

            // Reusing same idempotency key with different payload must throw 409 Conflict
            CreateOrderRequest diffReq = new CreateOrderRequest(
                    firstRestaurantId,
                    List.of(new CreateOrderRequest.OrderItemRequest("Idli", 1, new BigDecimal("50.00"))),
                    13.0900, 80.2800
            );
            assertThatThrownBy(() -> orderService.createOrder(diffReq, "idem-race-key-1", customerPrincipal))
                    .isInstanceOf(ConflictException.class);

            // 3. Create 300 orders, pay via signed webhook, transition ACCEPTED -> READY
            List<UUID> orderIds = new ArrayList<>(300);
            for (int i = 0; i < 300; i++) {
                UUID custId = actors.customers().get(i % actors.customers().size()).id();
                UUID restId = actors.restaurants().get(i % actors.restaurants().size()).id();
                UserPrincipal cust = new UserPrincipal(UUID.randomUUID(), custId, "c@t.local", UserRole.CUSTOMER);
                UserPrincipal rest = new UserPrincipal(UUID.randomUUID(), restId, "r@t.local", UserRole.RESTAURANT);

                CreateOrderRequest req = new CreateOrderRequest(
                        restId,
                        List.of(new CreateOrderRequest.OrderItemRequest("Biryani", 1, new BigDecimal("250.00"))),
                        13.0827 + (i % 10) * 0.001,
                        80.2707 + (i % 10) * 0.001
                );
                OrderResponse created = orderService.createOrder(req, "sim-order-" + i, cust).response();
                assertThat(created.total()).isEqualByComparingTo("250.00");

                // Signed payment webhook
                String payload = "{\"id\":\"evt_sim_" + i + "\",\"type\":\"payment.succeeded\",\"data\":{\"order_id\":\""
                        + created.id() + "\",\"amount\":250.00}}";
                long ts = Instant.now().getEpochSecond();
                String sig = "t=" + ts + ",v1=" + PaymentWebhookService.computeHmacSha256Hex(SIGNING_KEY, ts + "." + payload);
                paymentWebhookService.processWebhook(payload.getBytes(StandardCharsets.UTF_8), sig);

                stateMachine.transition(created.id(), OrderStatus.ACCEPTED, rest);
                stateMachine.transition(created.id(), OrderStatus.READY, rest);
                orderIds.add(created.id());
            }

            // The serial order fixture may take longer than the 60-second offline window.
            // Simulate a fresh GPS update before the race without altering production timeouts.
            for (var actor : actors.riders()) {
                var previous = locations.getRiderLocation(actor.id()).orElseThrow();
                locations.ingestLocation(actor.id(),
                        new com.tomato.location.dto.LocationUpdateRequest(previous.latitude(), previous.longitude(), null),
                        new UserPrincipal(UUID.randomUUID(), actor.id(), "rider@t.local", UserRole.RIDER));
            }

            // 4. Fire 600 parallel dispatch calls (2 concurrent workers per order) across 300 orders
            List<Callable<Boolean>> dispatchTasks = new ArrayList<>(600);
            for (UUID orderId : orderIds) {
                dispatchTasks.add(() -> dispatchEngineService.dispatchOrder(new DispatchMessage(orderId, 1, 10.0)));
                dispatchTasks.add(() -> dispatchEngineService.dispatchOrder(new DispatchMessage(orderId, 1, 10.0)));
            }
            for (Future<Boolean> f : pool.invokeAll(dispatchTasks)) {
                f.get();
            }

            // 5. All 100 riders concurrently accept their pending offers (including duplicate concurrent accept attempts)
            AtomicInteger acceptedCount = new AtomicInteger();
            List<Callable<Void>> acceptTasks = new ArrayList<>();
            for (EvalActorsResponse.RiderActor ra : actors.riders()) {
                UserPrincipal rp = new UserPrincipal(UUID.randomUUID(), ra.id(), "rider@t.local", UserRole.RIDER);
                RiderOffersResponse offers = offerService.getPendingOffers(ra.id(), rp);
                for (RiderOffersResponse.OfferSummary offer : offers.offers()) {
                    // Two threads race to accept the exact same offer
                    for (int t = 0; t < 2; t++) {
                        acceptTasks.add(() -> {
                            try {
                                offerService.acceptOffer(ra.id(), offer.offerId(), rp);
                                acceptedCount.incrementAndGet();
                            } catch (ConflictException ignored) {
                                // Second concurrent accept must be rejected with 409
                            }
                            return null;
                        });
                    }
                }
            }
            for (Future<Void> f : pool.invokeAll(acceptTasks)) {
                f.get();
            }

            // 6. Verify ALL invariants in PostgreSQL
            assertThat(acceptedCount.get()).as("all 200 slots used").isEqualTo(200);
            assertThat(operations.listRiders().getBody()).hasSize(100);
            assertThat(orderService.listOrders(OrderStatus.READY, customerPrincipal, 0, 2)).hasSize(2);
            assertThat(reliability.decisions(null)).hasSize(40);
            assertThat(reliability.metrics()).containsEntry("accepted",200L);

            for (UUID orderId : orderIds) {
                long activeAssignments = assignmentRepository.countByOrderIdAndAssignmentStatus(orderId, AssignmentStatus.ACTIVE);
                assertThat(activeAssignments).as("Order %s must have at most 1 active assignment", orderId).isLessThanOrEqualTo(1L);
            }

            List<Rider> allRiders = riderRepository.findAll();
            for (Rider r : allRiders) {
                assertThat(r.getActiveOrderCount() + r.getReservedOfferCount())
                        .as("Rider %s must never exceed capacity", r.getId())
                        .isLessThanOrEqualTo(r.getCapacity());
                long dbActive = assignmentRepository.countByRiderIdAndAssignmentStatus(r.getId(), AssignmentStatus.ACTIVE);
                assertThat((long) r.getActiveOrderCount())
                        .as("Rider %s active_order_count must match order_assignments", r.getId())
                        .isEqualTo(dbActive);
            }

            var overview = operations.getOverview().getBody();
            assertThat(overview).containsEntry("total_orders", 301L)
                    .containsEntry("total_riders", 100L)
                    .containsEntry("accepted_offers", (long) acceptedCount.get())
                    .containsEntry("orders_awaiting_dispatch", 300L - acceptedCount.get());
            assertThat(operations.listPayments().getBody()).hasSize(200);
            assertThat(operations.listOffers().getBody()).hasSize(Math.min(200, (int) offerRepository.count()));

            // No expired offers were accepted
            List<RiderOffer> allOffers = offerRepository.findAll();
            for (RiderOffer o : allOffers) {
                if (o.getOfferStatus() == OfferStatus.ACCEPTED) {
                    assertThat(o.getRespondedAt()).isBeforeOrEqualTo(o.getExpiresAt());
                }
            }
            // A waiting order must get a durable request when a slot reopens.
            var waiting = orderRepository.findAll().stream().filter(o -> o.getStatus()==OrderStatus.READY
                    && o.getAssignedRiderId()==null).findFirst().orElseThrow();
            UUID waitingId = waiting.getId();
            jdbc.update("update outbox_events set published_at=now() where aggregate_id=?",waitingId);
            jdbc.update("update orders set next_dispatch_at=now()-interval '1 day' where id=?",waitingId);
            assertThat(recovery.recoverDue()).isPositive();
            recovery.recoverDue();
            assertThat(jdbc.queryForObject("select next_dispatch_at>now() from orders where id=?",Boolean.class,waitingId)).isTrue();
            assertThat(jdbc.queryForObject("select count(*) from outbox_events where aggregate_id=? and event_type='ORDER_READY' and published_at is null",
                    Integer.class,waitingId)).isLessThanOrEqualTo(1);
            var assigned = orderRepository.findAll().stream().filter(o -> o.getAssignedRiderId()!=null).findFirst().orElseThrow();
            var admin = new UserPrincipal(UUID.randomUUID(),UUID.randomUUID(),"test@local",UserRole.ADMIN);
            stateMachine.transition(assigned.getId(),OrderStatus.CANCELLED,admin);
            assertThat(dispatchEngineService.dispatchOrder(new DispatchMessage(waitingId,5,20))).isTrue();
            var offer = offerRepository.findByOrderIdAndOfferStatus(waitingId,OfferStatus.PENDING).orElseThrow();
            jdbc.update("update rider_offers set expires_at=now()-interval '1 second' where id=?",offer.getId());
            assertThatThrownBy(() -> offerService.acceptOffer(offer.getRiderId(),offer.getId(),admin))
                    .isInstanceOf(ConflictException.class);
            assertThat(expiry.expireOffer(offer.getId())).isTrue();
            assertThat(expiry.expireOffer(offer.getId())).isFalse();
            assertThat(riderRepository.findById(offer.getRiderId()).orElseThrow().getReservedOfferCount()).isZero();

            var run = demo.start().get("id");
            var demoOrder = jdbc.queryForObject("select order_id from delivery_demos where id=?", UUID.class,run);
            for (int i=0; i<10; i++) {
                jdbc.update("update delivery_demos set due_at=now() where id=?",run);
                if (i==3) assertThat(dispatchEngineService.dispatchOrder(new DispatchMessage(demoOrder,1,5))).isTrue();
                driver.runDue();
                assertThat(demo.state(run)).containsEntry("step",i+1);
            }
            assertThat(demo.state(run)).containsEntry("status","DELIVERED").containsEntry("payment_status","SUCCESS");
        } finally {
            pool.shutdownNow();
        }
    }
}
