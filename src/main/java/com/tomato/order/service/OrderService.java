package com.tomato.order.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomato.auth.entity.UserRole;
import com.tomato.common.exception.BadRequestException;
import com.tomato.common.exception.ConflictException;
import com.tomato.common.exception.ForbiddenException;
import com.tomato.common.exception.ResourceNotFoundException;
import com.tomato.order.dto.CreateOrderRequest;
import com.tomato.order.dto.OrderResponse;
import com.tomato.order.entity.IdempotencyRecord;
import com.tomato.order.entity.Order;
import com.tomato.order.entity.OrderItem;
import com.tomato.order.entity.OrderStatus;
import com.tomato.order.entity.OrderStatusHistory;
import com.tomato.order.entity.PaymentStatus;
import com.tomato.order.repository.IdempotencyRecordRepository;
import com.tomato.order.repository.OrderRepository;
import com.tomato.order.repository.OrderStatusHistoryRepository;
import com.tomato.restaurant.entity.Restaurant;
import com.tomato.restaurant.repository.RestaurantRepository;
import com.tomato.security.UserPrincipal;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;

@Service
public class OrderService {

    private final OrderRepository orderRepository;
    private final OrderStatusHistoryRepository historyRepository;
    private final IdempotencyRecordRepository idempotencyRecordRepository;
    private final RestaurantRepository restaurantRepository;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactionTemplate;

    public OrderService(OrderRepository orderRepository,
                        OrderStatusHistoryRepository historyRepository,
                        IdempotencyRecordRepository idempotencyRecordRepository,
                        RestaurantRepository restaurantRepository,
                        ObjectMapper objectMapper,
                        PlatformTransactionManager transactionManager) {
        this.orderRepository = orderRepository;
        this.historyRepository = historyRepository;
        this.idempotencyRecordRepository = idempotencyRecordRepository;
        this.restaurantRepository = restaurantRepository;
        this.objectMapper = objectMapper;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    public record CreateOrderResult(OrderResponse response, boolean created) {}

    public CreateOrderResult createOrder(CreateOrderRequest request, String idempotencyKey, UserPrincipal actor) {
        if (actor.getRole() != UserRole.CUSTOMER) {
            throw new ForbiddenException("Only customers can create orders");
        }
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new BadRequestException("Idempotency-Key header is required");
        }

        UUID customerId = actor.getActorId();
        String requestHash = computeRequestHash(request);

        Optional<IdempotencyRecord> existing = idempotencyRecordRepository
                .findByCustomerIdAndIdempotencyKey(customerId, idempotencyKey);
        if (existing.isPresent()) {
            return handleExistingIdempotencyRecord(existing.get(), requestHash);
        }

        try {
            OrderResponse created = transactionTemplate.execute(status ->
                    persistOrderAndIdempotencyRecord(request, idempotencyKey, requestHash, customerId));
            return new CreateOrderResult(created, true);
        } catch (DataIntegrityViolationException ex) {
            // Concurrent request inserted the same (customer_id, idempotency_key) first
            IdempotencyRecord raceWinner = idempotencyRecordRepository
                    .findByCustomerIdAndIdempotencyKey(customerId, idempotencyKey)
                    .orElseThrow(() -> ex);
            return handleExistingIdempotencyRecord(raceWinner, requestHash);
        }
    }

    private OrderResponse persistOrderAndIdempotencyRecord(CreateOrderRequest request,
                                                           String idempotencyKey,
                                                           String requestHash,
                                                           UUID customerId) {
        Restaurant restaurant = restaurantRepository.findById(request.restaurantId())
                .orElseThrow(() -> new ResourceNotFoundException("Restaurant not found: " + request.restaurantId()));

        Instant now = Instant.now();
        Order order = new Order();
        order.setId(UUID.randomUUID());
        order.setCustomerId(customerId);
        order.setRestaurantId(restaurant.getId());
        order.setStatus(OrderStatus.PLACED);
        order.setPaymentStatus(PaymentStatus.PENDING);
        order.setPickupLatitude(restaurant.getLatitude());
        order.setPickupLongitude(restaurant.getLongitude());
        order.setDeliveryLatitude(request.deliveryLatitude());
        order.setDeliveryLongitude(request.deliveryLongitude());
        order.setCreatedAt(now);
        order.setUpdatedAt(now);

        BigDecimal total = BigDecimal.ZERO;
        for (CreateOrderRequest.OrderItemRequest itemReq : request.items()) {
            BigDecimal unitPrice = itemReq.unitPrice().setScale(2, RoundingMode.HALF_UP);
            BigDecimal lineTotal = unitPrice.multiply(BigDecimal.valueOf(itemReq.quantity()));
            total = total.add(lineTotal);
            order.addItem(new OrderItem(UUID.randomUUID(), itemReq.name().trim(), itemReq.quantity(), unitPrice));
        }
        order.setTotal(total.setScale(2, RoundingMode.HALF_UP));

        orderRepository.save(order);

        historyRepository.save(new OrderStatusHistory(
                UUID.randomUUID(),
                order.getId(),
                null,
                OrderStatus.PLACED.name(),
                "CUSTOMER:" + customerId,
                now
        ));

        OrderResponse response = OrderResponse.from(order);
        String snapshot = serialize(response);
        idempotencyRecordRepository.saveAndFlush(new IdempotencyRecord(
                UUID.randomUUID(),
                idempotencyKey,
                customerId,
                requestHash,
                snapshot,
                now
        ));

        return response;
    }

    @Transactional(readOnly = true)
    public OrderResponse getOrder(UUID orderId, UserPrincipal actor) {
        Order order = orderRepository.findByIdWithItems(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found: " + orderId));
        validateReadAccess(order, actor);
        return OrderResponse.from(order);
    }

    @Transactional(readOnly = true)
    public java.util.List<OrderResponse> listOrders(OrderStatus statusFilter, UserPrincipal actor, int page, int size) {
        if (page < 0 || page > 1000000 || size < 1 || size > 200) {
            throw new BadRequestException("page must be 0-1000000 and size must be 1-200");
        }
        UUID id = actor.getActorId();
        if (id == null && actor.getRole() != UserRole.ADMIN) throw new ForbiddenException("Missing actor");
        var ids = orderRepository.pageIds(actor.getRole() == UserRole.CUSTOMER ? id : null,
                actor.getRole() == UserRole.RESTAURANT ? id : null,
                actor.getRole() == UserRole.RIDER ? id : null, statusFilter,
                org.springframework.data.domain.PageRequest.of(page, size));
        if (ids.isEmpty()) return java.util.List.of();
        return orderRepository.fetchPage(ids).stream().map(OrderResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public java.util.List<java.util.Map<String, Object>> getOrderTimeline(UUID orderId, UserPrincipal actor) {
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found: " + orderId));
        validateReadAccess(order, actor);
        return historyRepository.findByOrderIdOrderByCreatedAtAsc(orderId).stream()
                .map(h -> {
                    java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
                    m.put("id", h.getId().toString());
                    m.put("previous_status", h.getPreviousStatus());
                    m.put("new_status", h.getNewStatus());
                    m.put("changed_by", h.getChangedBy());
                    m.put("created_at", h.getCreatedAt().toString());
                    return m;
                })
                .toList();
    }

    public void validateReadAccess(Order order, UserPrincipal actor) {
        boolean allowed = switch (actor.getRole()) {
            case ADMIN -> true;
            case CUSTOMER -> order.getCustomerId().equals(actor.getActorId());
            case RESTAURANT -> order.getRestaurantId().equals(actor.getActorId());
            case RIDER -> actor.getActorId().equals(order.getAssignedRiderId());
        };
        if (!allowed) {
            throw new ForbiddenException("You do not have access to this order");
        }
    }

    private CreateOrderResult handleExistingIdempotencyRecord(IdempotencyRecord record, String requestHash) {
        if (!record.getRequestHash().equals(requestHash)) {
            throw new ConflictException("Idempotency-Key was already used with a different request payload");
        }
        try {
            OrderResponse original = objectMapper.readValue(record.getResponseSnapshot(), OrderResponse.class);
            return new CreateOrderResult(original, false);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to deserialize idempotency snapshot", e);
        }
    }

    private String computeRequestHash(CreateOrderRequest request) {
        String canonical = serialize(request);
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private String serialize(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("JSON serialization failed", e);
        }
    }
}
