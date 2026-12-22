package com.tomato.support.service;

import com.tomato.location.dto.RiderLocation;
import com.tomato.location.service.LocationService;
import com.tomato.operations.dto.DelayClassificationResult;
import com.tomato.operations.service.DelayClassificationService;
import com.tomato.order.entity.Order;
import com.tomato.order.entity.OrderStatusHistory;
import com.tomato.order.repository.OrderRepository;
import com.tomato.order.repository.OrderStatusHistoryRepository;
import com.tomato.tracking.service.EtaCalculator;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Grounded backend tool implementations invoked by AI Customer Support.
 * Every method reads directly from PostgreSQL/Redis — never fabricated data.
 */
@Service
public class SupportToolsService {

    private final OrderRepository orderRepository;
    private final OrderStatusHistoryRepository historyRepository;
    private final LocationService locationService;
    private final EtaCalculator etaCalculator;
    private final DelayClassificationService delayClassificationService;

    public SupportToolsService(OrderRepository orderRepository,
                               OrderStatusHistoryRepository historyRepository,
                               LocationService locationService,
                               EtaCalculator etaCalculator,
                               DelayClassificationService delayClassificationService) {
        this.orderRepository = orderRepository;
        this.historyRepository = historyRepository;
        this.locationService = locationService;
        this.etaCalculator = etaCalculator;
        this.delayClassificationService = delayClassificationService;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getOrderStatus(UUID orderId) {
        Optional<Order> opt = orderRepository.findById(orderId);
        if (opt.isEmpty()) {
            return Map.of("found", false, "message", "Order not found");
        }
        Order order = opt.get();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("found", true);
        result.put("order_id", order.getId().toString());
        result.put("status", order.getStatus().name());
        result.put("payment_status", order.getPaymentStatus().name());
        result.put("total", order.getTotal());
        result.put("assigned_rider_id", order.getAssignedRiderId() != null ? order.getAssignedRiderId().toString() : null);
        result.put("created_at", order.getCreatedAt().toString());
        result.put("updated_at", order.getUpdatedAt().toString());
        result.put("ready_at", order.getReadyAt() != null ? order.getReadyAt().toString() : null);
        result.put("delivered_at", order.getDeliveredAt() != null ? order.getDeliveredAt().toString() : null);
        return result;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getRiderLocation(UUID orderId) {
        Optional<Order> opt = orderRepository.findById(orderId);
        if (opt.isEmpty()) {
            return Map.of("available", false, "message", "Order not found");
        }
        Order order = opt.get();
        if (order.getAssignedRiderId() == null) {
            return Map.of("available", false, "message", "No rider is assigned to this order yet");
        }
        Optional<RiderLocation> loc = locationService.getRiderLocation(order.getAssignedRiderId());
        if (loc.isEmpty()) {
            return Map.of("available", false, "rider_id", order.getAssignedRiderId().toString(),
                    "message", "Live rider location is currently unavailable");
        }
        RiderLocation rl = loc.get();
        return Map.of(
                "available", true,
                "rider_id", order.getAssignedRiderId().toString(),
                "latitude", rl.latitude(),
                "longitude", rl.longitude(),
                "timestamp", rl.timestamp().toString()
        );
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getOrderETA(UUID orderId) {
        Optional<Order> opt = orderRepository.findById(orderId);
        if (opt.isEmpty()) {
            return Map.of("available", false, "message", "Order not found");
        }
        Order order = opt.get();
        Double lat = null;
        Double lng = null;
        if (order.getAssignedRiderId() != null) {
            Optional<RiderLocation> loc = locationService.getRiderLocation(order.getAssignedRiderId());
            if (loc.isPresent()) {
                lat = loc.get().latitude();
                lng = loc.get().longitude();
            }
        }
        Long etaSeconds = etaCalculator.calculateEtaSeconds(order, lat, lng);
        if (etaSeconds == null) {
            return Map.of("available", false, "message", "ETA cannot be calculated yet (no live rider location available)");
        }
        return Map.of(
                "available", true,
                "eta_seconds", etaSeconds,
                "eta_minutes", Math.max(1, Math.round(etaSeconds / 60.0)),
                "note", "Estimated straight-line baseline ETA"
        );
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getOrderTimeline(UUID orderId) {
        if (!orderRepository.existsById(orderId)) {
            return Map.of("found", false, "events", List.of());
        }
        List<Map<String, Object>> events = historyRepository.findByOrderIdOrderByCreatedAtAsc(orderId)
                .stream()
                .map(h -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("previous_status", h.getPreviousStatus());
                    row.put("new_status", h.getNewStatus());
                    row.put("changed_by", h.getChangedBy());
                    row.put("timestamp", h.getCreatedAt().toString());
                    return row;
                })
                .toList();
        return Map.of("found", true, "events", events);
    }

    @Transactional(readOnly = true)
    public DelayClassificationResult classifyDelayReason(UUID orderId) {
        return delayClassificationService.classifyDelay(orderId);
    }
}
