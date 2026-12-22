package com.tomato.order.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.tomato.order.entity.Order;
import com.tomato.order.entity.OrderStatus;
import com.tomato.order.entity.PaymentStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record OrderResponse(
        UUID id,
        OrderStatus status,
        BigDecimal total,
        @JsonProperty("payment_status") PaymentStatus paymentStatus,
        @JsonProperty("customer_id") UUID customerId,
        @JsonProperty("restaurant_id") UUID restaurantId,
        @JsonProperty("assigned_rider_id") UUID assignedRiderId,
        @JsonProperty("pickup_latitude") double pickupLatitude,
        @JsonProperty("pickup_longitude") double pickupLongitude,
        @JsonProperty("delivery_latitude") double deliveryLatitude,
        @JsonProperty("delivery_longitude") double deliveryLongitude,
        List<OrderItemResponse> items,
        @JsonProperty("created_at") Instant createdAt,
        @JsonProperty("updated_at") Instant updatedAt,
        @JsonProperty("ready_at") Instant readyAt,
        @JsonProperty("delivered_at") Instant deliveredAt
) {
    public record OrderItemResponse(
            UUID id,
            String name,
            int quantity,
            @JsonProperty("unit_price") BigDecimal unitPrice
    ) {}

    public static OrderResponse from(Order order) {
        List<OrderItemResponse> itemResponses = order.getItems().stream()
                .map(i -> new OrderItemResponse(i.getId(), i.getName(), i.getQuantity(), i.getUnitPrice()))
                .toList();
        return new OrderResponse(
                order.getId(),
                order.getStatus(),
                order.getTotal(),
                order.getPaymentStatus(),
                order.getCustomerId(),
                order.getRestaurantId(),
                order.getAssignedRiderId(),
                order.getPickupLatitude(),
                order.getPickupLongitude(),
                order.getDeliveryLatitude(),
                order.getDeliveryLongitude(),
                itemResponses,
                order.getCreatedAt(),
                order.getUpdatedAt(),
                order.getReadyAt(),
                order.getDeliveredAt()
        );
    }
}
