package com.tomato.order.state;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomato.auth.entity.UserRole;
import com.tomato.common.exception.ForbiddenException;
import com.tomato.common.exception.InvalidTransitionException;
import com.tomato.common.exception.ResourceNotFoundException;
import com.tomato.config.AppProperties;
import com.tomato.dispatch.dto.DispatchMessage;
import com.tomato.dispatch.entity.AssignmentStatus;
import com.tomato.dispatch.entity.OrderAssignment;
import com.tomato.dispatch.repository.OrderAssignmentRepository;
import com.tomato.offer.entity.OfferStatus;
import com.tomato.offer.entity.RiderOffer;
import com.tomato.offer.repository.RiderOfferRepository;
import com.tomato.order.dto.OrderResponse;
import com.tomato.order.entity.Order;
import com.tomato.order.entity.OrderStatus;
import com.tomato.order.entity.OrderStatusHistory;
import com.tomato.order.entity.OutboxEvent;
import com.tomato.order.entity.PaymentStatus;
import com.tomato.order.repository.OrderRepository;
import com.tomato.order.repository.OrderStatusHistoryRepository;
import com.tomato.order.repository.OutboxEventRepository;
import com.tomato.rider.entity.Rider;
import com.tomato.rider.repository.RiderRepository;
import com.tomato.security.UserPrincipal;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@Service
public class OrderStateMachine {

    private final OrderRepository orderRepository;
    private final OrderStatusHistoryRepository historyRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final OrderAssignmentRepository assignmentRepository;
    private final RiderOfferRepository offerRepository;
    private final RiderRepository riderRepository;
    private final ObjectMapper objectMapper;
    private final AppProperties properties;

    public OrderStateMachine(OrderRepository orderRepository,
                             OrderStatusHistoryRepository historyRepository,
                             OutboxEventRepository outboxEventRepository,
                             OrderAssignmentRepository assignmentRepository,
                             RiderOfferRepository offerRepository,
                             RiderRepository riderRepository,
                             ObjectMapper objectMapper,
                             AppProperties properties) {
        this.orderRepository = orderRepository;
        this.historyRepository = historyRepository;
        this.outboxEventRepository = outboxEventRepository;
        this.assignmentRepository = assignmentRepository;
        this.offerRepository = offerRepository;
        this.riderRepository = riderRepository;
        this.objectMapper = objectMapper;
        this.properties = properties;
    }

    @Transactional
    public OrderResponse transition(UUID orderId, OrderStatus targetStatus, UserPrincipal actor) {
        // Canonical lock order: Order first, then Rider (if needed), then Offer
        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found: " + orderId));

        OrderStatus currentStatus = order.getStatus();
        validateTransitionAndAuthorization(order, currentStatus, targetStatus, actor);

        Instant now = Instant.now();
        order.setStatus(targetStatus);
        order.setUpdatedAt(now);

        if (targetStatus == OrderStatus.READY) {
            order.setReadyAt(now);
        } else if (targetStatus == OrderStatus.DELIVERED) {
            order.setDeliveredAt(now);
            completeActiveAssignment(order, now);
        } else if (targetStatus == OrderStatus.CANCELLED) {
            releaseActiveAssignmentAndPendingOffers(order, now);
        }

        orderRepository.save(order);

        historyRepository.save(new OrderStatusHistory(
                UUID.randomUUID(),
                order.getId(),
                currentStatus.name(),
                targetStatus.name(),
                actor.getRole().name() + ":" + actor.getActorId(),
                now
        ));

        // Publish status change event via transactional outbox
        publishOutbox(order.getId(), "ORDER_STATUS_CHANGED", Map.of(
                "orderId", order.getId().toString(),
                "status", targetStatus.name(),
                "riderId", order.getAssignedRiderId() != null ? order.getAssignedRiderId().toString() : "",
                "timestamp", now.toString()
        ), now);

        // Trigger async dispatch via RabbitMQ outbox ONLY when order transitions to READY
        if (targetStatus == OrderStatus.READY) {
            DispatchMessage dispatchMsg = new DispatchMessage(
                    order.getId(),
                    1,
                    properties.getDispatch().getInitialRadiusKm()
            );
            publishOutbox(order.getId(), "ORDER_READY", dispatchMsg, now);
        }

        // Eagerly initialize items inside transaction for DTO conversion
        order.getItems().size();
        return OrderResponse.from(order);
    }

    private void validateTransitionAndAuthorization(Order order, OrderStatus current, OrderStatus target, UserPrincipal actor) {
        if (current == target) {
            throw new InvalidTransitionException("Order is already in status " + current);
        }

        if (target == OrderStatus.CANCELLED) {
            validateCancellation(order, current, actor);
            return;
        }

        boolean legalStep = switch (current) {
            case PLACED -> target == OrderStatus.ACCEPTED;
            case ACCEPTED -> target == OrderStatus.READY;
            case READY -> target == OrderStatus.PICKED_UP;
            case PICKED_UP -> target == OrderStatus.DELIVERED;
            case DELIVERED, CANCELLED -> false;
        };

        if (!legalStep) {
            throw new InvalidTransitionException("Illegal status transition from " + current + " to " + target);
        }

        switch (target) {
            case ACCEPTED -> {
                requireRestaurantOwnerOrAdmin(order, actor);
                if (order.getPaymentStatus() != PaymentStatus.SUCCESS) {
                    throw new InvalidTransitionException("Order cannot be ACCEPTED until payment is verified (current payment_status: " + order.getPaymentStatus() + ")");
                }
            }
            case READY -> requireRestaurantOwnerOrAdmin(order, actor);
            case PICKED_UP -> {
                requireAssignedRiderOrAdmin(order, actor);
                if (order.getAssignedRiderId() == null) {
                    throw new InvalidTransitionException("Order cannot be PICKED_UP without an assigned rider");
                }
            }
            case DELIVERED -> requireAssignedRiderOrAdmin(order, actor);
            default -> throw new InvalidTransitionException("Unsupported target status: " + target);
        }
    }

    private void validateCancellation(Order order, OrderStatus current, UserPrincipal actor) {
        if (current == OrderStatus.DELIVERED || current == OrderStatus.CANCELLED) {
            throw new InvalidTransitionException("Cannot cancel an order in status " + current);
        }

        if (actor.getRole() == UserRole.ADMIN) {
            return;
        }

        boolean beforePickup = current == OrderStatus.PLACED || current == OrderStatus.ACCEPTED || current == OrderStatus.READY;
        if (!beforePickup) {
            throw new InvalidTransitionException("Order cannot be cancelled after pickup (current status: " + current + ")");
        }

        if (actor.getRole() == UserRole.CUSTOMER) {
            if (!order.getCustomerId().equals(actor.getActorId())) {
                throw new ForbiddenException("Customer does not own this order");
            }
        } else if (actor.getRole() == UserRole.RESTAURANT) {
            if (!order.getRestaurantId().equals(actor.getActorId())) {
                throw new ForbiddenException("Restaurant does not own this order");
            }
        } else {
            throw new ForbiddenException("Role " + actor.getRole() + " is not permitted to cancel orders");
        }
    }

    private void requireRestaurantOwnerOrAdmin(Order order, UserPrincipal actor) {
        if (actor.getRole() == UserRole.ADMIN) {
            return;
        }
        if (actor.getRole() != UserRole.RESTAURANT || !order.getRestaurantId().equals(actor.getActorId())) {
            throw new ForbiddenException("Only the owning restaurant or an admin can perform this transition");
        }
    }

    private void requireAssignedRiderOrAdmin(Order order, UserPrincipal actor) {
        if (actor.getRole() == UserRole.ADMIN) {
            return;
        }
        if (actor.getRole() != UserRole.RIDER || !actor.getActorId().equals(order.getAssignedRiderId())) {
            throw new ForbiddenException("Only the assigned rider or an admin can perform this transition");
        }
    }

    private void completeActiveAssignment(Order order, Instant now) {
        assignmentRepository.findByOrderIdAndAssignmentStatus(order.getId(), AssignmentStatus.ACTIVE)
                .ifPresent(assignment -> {
                    Rider rider = riderRepository.findByIdForUpdate(assignment.getRiderId()).orElse(null);
                    assignment.setAssignmentStatus(AssignmentStatus.COMPLETED);
                    assignment.setReleasedAt(now);
                    assignmentRepository.save(assignment);
                    if (rider != null && rider.getActiveOrderCount() > 0) {
                        rider.setActiveOrderCount(rider.getActiveOrderCount() - 1);
                        rider.refreshAvailabilityAfterCountChange();
                        riderRepository.save(rider);
                    }
                });
    }

    private void releaseActiveAssignmentAndPendingOffers(Order order, Instant now) {
        assignmentRepository.findByOrderIdAndAssignmentStatus(order.getId(), AssignmentStatus.ACTIVE)
                .ifPresent(assignment -> {
                    Rider rider = riderRepository.findByIdForUpdate(assignment.getRiderId()).orElse(null);
                    assignment.setAssignmentStatus(AssignmentStatus.RELEASED);
                    assignment.setReleasedAt(now);
                    assignmentRepository.save(assignment);
                    if (rider != null && rider.getActiveOrderCount() > 0) {
                        rider.setActiveOrderCount(rider.getActiveOrderCount() - 1);
                        rider.refreshAvailabilityAfterCountChange();
                        riderRepository.save(rider);
                    }
                });

        offerRepository.findByOrderIdAndOfferStatus(order.getId(), OfferStatus.PENDING)
                .ifPresent(offer -> {
                    Rider rider = riderRepository.findByIdForUpdate(offer.getRiderId()).orElse(null);
                    RiderOffer lockedOffer = offerRepository.findByIdForUpdate(offer.getId()).orElse(offer);
                    if (lockedOffer.getOfferStatus() == OfferStatus.PENDING) {
                        lockedOffer.setOfferStatus(OfferStatus.CANCELLED);
                        lockedOffer.setRespondedAt(now);
                        offerRepository.save(lockedOffer);
                        if (rider != null && rider.getReservedOfferCount() > 0) {
                            rider.setReservedOfferCount(rider.getReservedOfferCount() - 1);
                            rider.refreshAvailabilityAfterCountChange();
                            riderRepository.save(rider);
                        }
                    }
                });
    }

    private void publishOutbox(UUID aggregateId, String eventType, Object payloadObj, Instant now) {
        try {
            String json = objectMapper.writeValueAsString(payloadObj);
            outboxEventRepository.save(new OutboxEvent(
                    UUID.randomUUID(),
                    "ORDER",
                    aggregateId,
                    eventType,
                    json,
                    now
            ));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize outbox payload", e);
        }
    }
}
