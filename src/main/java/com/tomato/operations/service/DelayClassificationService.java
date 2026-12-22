package com.tomato.operations.service;

import com.tomato.common.exception.ResourceNotFoundException;
import com.tomato.offer.entity.OfferStatus;
import com.tomato.offer.entity.RiderOffer;
import com.tomato.offer.repository.RiderOfferRepository;
import com.tomato.operations.dto.DelayCategory;
import com.tomato.operations.dto.DelayClassificationResult;
import com.tomato.order.entity.Order;
import com.tomato.order.entity.OrderStatus;
import com.tomato.order.entity.OrderStatusHistory;
import com.tomato.order.entity.PaymentStatus;
import com.tomato.order.repository.OrderRepository;
import com.tomato.order.repository.OrderStatusHistoryRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class DelayClassificationService {

    private static final long PAYMENT_DELAY_SECONDS = 120;
    private static final long PREP_DELAY_SECONDS = 900;
    private static final long DISPATCH_DELAY_SECONDS = 120;
    private static final long TRAVEL_DELAY_SECONDS = 1200;

    private final OrderRepository orderRepository;
    private final OrderStatusHistoryRepository historyRepository;
    private final RiderOfferRepository offerRepository;

    public DelayClassificationService(OrderRepository orderRepository,
                                      OrderStatusHistoryRepository historyRepository,
                                      RiderOfferRepository offerRepository) {
        this.orderRepository = orderRepository;
        this.historyRepository = historyRepository;
        this.offerRepository = offerRepository;
    }

    @Transactional(readOnly = true)
    public DelayClassificationResult classifyDelay(UUID orderId) {
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found: " + orderId));

        Instant now = Instant.now();
        List<OrderStatusHistory> timeline = historyRepository.findByOrderIdOrderByCreatedAtAsc(orderId);
        List<RiderOffer> offers = offerRepository.findByOrderIdOrderByCreatedAtAsc(orderId);

        Map<String, Object> evidence = new LinkedHashMap<>();
        evidence.put("order_status", order.getStatus().name());
        evidence.put("payment_status", order.getPaymentStatus().name());
        evidence.put("created_at", order.getCreatedAt().toString());
        evidence.put("total_offers_sent", offers.size());

        long expiredOrRejectedOffers = offers.stream()
                .filter(o -> o.getOfferStatus() == OfferStatus.EXPIRED || o.getOfferStatus() == OfferStatus.REJECTED)
                .count();
        evidence.put("expired_or_rejected_offers", expiredOrRejectedOffers);

        // 1. Payment delay
        if (order.getStatus() == OrderStatus.PLACED && order.getPaymentStatus() != PaymentStatus.SUCCESS) {
            long waitSec = Duration.between(order.getCreatedAt(), now).getSeconds();
            evidence.put("seconds_waiting_for_payment", waitSec);
            if (waitSec >= PAYMENT_DELAY_SECONDS || order.getPaymentStatus() == PaymentStatus.FAILED) {
                return new DelayClassificationResult(
                        DelayCategory.PAYMENT_DELAY,
                        "Order is waiting on payment verification (" + order.getPaymentStatus() + ") for " + waitSec + " seconds.",
                        evidence
                );
            }
        }

        // 2. Restaurant preparation delay
        if (order.getStatus() == OrderStatus.ACCEPTED) {
            Instant acceptedAt = findStatusTimestamp(timeline, OrderStatus.ACCEPTED).orElse(order.getUpdatedAt());
            long prepSec = Duration.between(acceptedAt, now).getSeconds();
            evidence.put("seconds_in_preparation", prepSec);
            if (prepSec >= PREP_DELAY_SECONDS) {
                return new DelayClassificationResult(
                        DelayCategory.RESTAURANT_PREPARATION_DELAY,
                        "Restaurant has been preparing the order for " + prepSec + " seconds.",
                        evidence
                );
            }
        }

        // 3. Ready but unassigned -> RIDER_UNAVAILABLE or DISPATCH_DELAY
        if (order.getStatus() == OrderStatus.READY && order.getAssignedRiderId() == null) {
            Instant readyAt = order.getReadyAt() != null ? order.getReadyAt() : order.getUpdatedAt();
            long waitingSinceReady = Duration.between(readyAt, now).getSeconds();
            evidence.put("seconds_waiting_since_ready", waitingSinceReady);

            if (offers.isEmpty()) {
                return new DelayClassificationResult(
                        DelayCategory.RIDER_UNAVAILABLE,
                        "Order is READY for " + waitingSinceReady + "s with no available riders offered yet.",
                        evidence
                );
            }
            if (expiredOrRejectedOffers > 0 || waitingSinceReady >= DISPATCH_DELAY_SECONDS) {
                return new DelayClassificationResult(
                        DelayCategory.DISPATCH_DELAY,
                        "Order is READY for " + waitingSinceReady + "s; " + expiredOrRejectedOffers + " offer(s) expired or were rejected.",
                        evidence
                );
            }
        }

        // 4. Rider travel delay (assigned & READY waiting pickup, or PICKED_UP in transit)
        if ((order.getStatus() == OrderStatus.READY && order.getAssignedRiderId() != null)
                || order.getStatus() == OrderStatus.PICKED_UP) {
            Instant stageStart = order.getStatus() == OrderStatus.PICKED_UP
                    ? findStatusTimestamp(timeline, OrderStatus.PICKED_UP).orElse(order.getUpdatedAt())
                    : (order.getReadyAt() != null ? order.getReadyAt() : order.getUpdatedAt());
            long transitSec = Duration.between(stageStart, now).getSeconds();
            evidence.put("seconds_in_current_rider_stage", transitSec);
            if (transitSec >= TRAVEL_DELAY_SECONDS) {
                return new DelayClassificationResult(
                        DelayCategory.RIDER_TRAVEL_DELAY,
                        "Rider has been in stage " + order.getStatus() + " for " + transitSec + " seconds.",
                        evidence
                );
            }
        }

        return new DelayClassificationResult(
                DelayCategory.UNKNOWN,
                "No abnormal delay detected based on current timestamps; order is currently " + order.getStatus() + ".",
                evidence
        );
    }

    private java.util.Optional<Instant> findStatusTimestamp(List<OrderStatusHistory> timeline, OrderStatus status) {
        return timeline.stream()
                .filter(h -> status.name().equals(h.getNewStatus()))
                .map(OrderStatusHistory::getCreatedAt)
                .findFirst();
    }
}
