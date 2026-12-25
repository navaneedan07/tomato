package com.tomato.operations.controller;

import com.tomato.location.dto.RiderLocation;
import com.tomato.location.service.LocationService;
import com.tomato.offer.repository.RiderOfferRepository;
import com.tomato.operations.dto.DelayClassificationResult;
import com.tomato.operations.service.DelayClassificationService;
import com.tomato.order.entity.OrderStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import com.tomato.payment.repository.PaymentEventRepository;
import com.tomato.rider.repository.RiderRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@RestController
@RequestMapping("/api/ops")
@Tag(name = "Operations", description = "Admin operational diagnostics, overview metrics, riders, offers, and payments")
public class OperationsController {

    private final DelayClassificationService delayClassificationService;
    private final JdbcTemplate jdbc;
    private final RiderRepository riderRepository;
    private final RiderOfferRepository offerRepository;
    private final PaymentEventRepository paymentEventRepository;
    private final LocationService locationService;

    public OperationsController(DelayClassificationService delayClassificationService,
                                JdbcTemplate jdbc,
                                RiderRepository riderRepository,
                                RiderOfferRepository offerRepository,
                                PaymentEventRepository paymentEventRepository,
                                LocationService locationService) {
        this.delayClassificationService = delayClassificationService;
        this.jdbc = jdbc;
        this.riderRepository = riderRepository;
        this.offerRepository = offerRepository;
        this.paymentEventRepository = paymentEventRepository;
        this.locationService = locationService;
    }

    @GetMapping("/overview")
    @Operation(summary = "Real-time operational overview metrics (ADMIN only)")
    public ResponseEntity<Map<String, Object>> getOverview() {
        // One snapshot, one scan per table, one database round trip.
        Map<String, Object> res = new LinkedHashMap<>(jdbc.queryForMap("""
                SELECT * FROM (
                    SELECT count(*) AS total_orders,
                           count(*) FILTER (WHERE status = 'READY' AND assigned_rider_id IS NULL) AS orders_awaiting_dispatch,
                           count(*) FILTER (WHERE status = 'PLACED') AS placed,
                           count(*) FILTER (WHERE status = 'ACCEPTED') AS accepted,
                           count(*) FILTER (WHERE status = 'READY') AS ready,
                           count(*) FILTER (WHERE status = 'PICKED_UP') AS picked_up,
                           count(*) FILTER (WHERE status = 'DELIVERED') AS delivered,
                           count(*) FILTER (WHERE status = 'CANCELLED') AS cancelled
                    FROM orders
                ) o CROSS JOIN (
                    SELECT count(*) AS total_riders,
                           count(*) FILTER (WHERE availability_status = 'ONLINE') AS available_riders,
                           count(*) FILTER (WHERE availability_status = 'BUSY') AS busy_riders,
                           count(*) FILTER (WHERE availability_status = 'OFFLINE') AS offline_riders
                    FROM riders
                ) r CROSS JOIN (
                    SELECT count(*) FILTER (WHERE offer_status = 'PENDING') AS pending_offers,
                           count(*) FILTER (WHERE offer_status = 'ACCEPTED') AS accepted_offers,
                           count(*) FILTER (WHERE offer_status = 'EXPIRED') AS expired_offers,
                           count(*) FILTER (WHERE offer_status = 'REJECTED') AS rejected_offers
                    FROM rider_offers
                ) f
                """));
        Map<String, Object> ordersByStatus = new LinkedHashMap<>();
        for (OrderStatus status : OrderStatus.values()) {
            ordersByStatus.put(status.name(), res.remove(status.name().toLowerCase(java.util.Locale.ROOT)));
        }
        res.put("orders_by_status", ordersByStatus);
        res.put("active_deliveries", ordersByStatus.get("PICKED_UP"));
        res.put("delivered_orders", ordersByStatus.get("DELIVERED"));
        res.put("cancelled_orders", ordersByStatus.get("CANCELLED"));
        res.put("online_heartbeat_riders", locationService.countOnlineRiders());
        return ResponseEntity.ok(res);
    }

    @GetMapping("/riders")
    @Operation(summary = "List all riders with real availability, capacity, and live Redis coordinates (ADMIN only)")
    public ResponseEntity<List<Map<String, Object>>> listRiders() {
        var riders = riderRepository.findAll(Sort.by(Sort.Direction.DESC, "createdAt"));
        var positions = locationService.positions(riders.stream().map(r -> r.getId()).toList());
        List<Map<String, Object>> list = riders.stream()
                .map(r -> {
                    Optional<RiderLocation> loc = positions.get(r.getId()).location();
                    boolean online = positions.get(r.getId()).online();
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("id", r.getId().toString());
                    m.put("name", r.getName());
                    m.put("capacity", r.getCapacity());
                    m.put("active_order_count", r.getActiveOrderCount());
                    m.put("reserved_offer_count", r.getReservedOfferCount());
                    m.put("availability_status", r.getAvailabilityStatus().name());
                    m.put("online", online);
                    m.put("latitude", loc.map(RiderLocation::latitude).orElse(null));
                    m.put("longitude", loc.map(RiderLocation::longitude).orElse(null));
                    m.put("last_location_at", loc.map(l -> l.timestamp().toString())
                            .orElse(r.getLastLocationAt() != null ? r.getLastLocationAt().toString() : null));
                    return m;
                })
                .toList();
        return ResponseEntity.ok(list);
    }

    @GetMapping("/offers")
    @Operation(summary = "List recent rider offers for dispatch monitoring (ADMIN only)")
    public ResponseEntity<List<Map<String, Object>>> listOffers() {
        List<Map<String, Object>> list = offerRepository.findTop200ByOrderByCreatedAtDesc()
                .stream()
                .map(o -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("id", o.getId().toString());
                    m.put("order_id", o.getOrderId().toString());
                    m.put("rider_id", o.getRiderId().toString());
                    m.put("offer_status", o.getOfferStatus().name());
                    m.put("expires_at", o.getExpiresAt().toString());
                    m.put("created_at", o.getCreatedAt().toString());
                    m.put("responded_at", o.getRespondedAt() != null ? o.getRespondedAt().toString() : null);
                    return m;
                })
                .toList();
        return ResponseEntity.ok(list);
    }

    @GetMapping("/payments")
    @Operation(summary = "List verified payment webhook events (ADMIN only)")
    public ResponseEntity<List<Map<String, Object>>> listPayments() {
        List<Map<String, Object>> list = paymentEventRepository.findTop200ByOrderByReceivedAtDesc()
                .stream()
                .map(p -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("id", p.getId().toString());
                    m.put("provider_event_id", p.getProviderEventId());
                    m.put("order_id", p.getOrderId().toString());
                    m.put("event_type", p.getEventType());
                    m.put("amount", p.getAmount());
                    m.put("processing_status", p.getProcessingStatus());
                    m.put("received_at", p.getReceivedAt().toString());
                    return m;
                })
                .toList();
        return ResponseEntity.ok(list);
    }

    @GetMapping("/orders/{id}/delay")
    @Operation(summary = "Classify delay reason for an order (ADMIN only)")
    public ResponseEntity<DelayClassificationResult> getDelayClassification(@PathVariable UUID id) {
        return ResponseEntity.ok(delayClassificationService.classifyDelay(id));
    }
}
