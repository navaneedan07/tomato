package com.tomato.order.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public record CreateOrderRequest(
        @NotNull @JsonAlias("restaurant_id") UUID restaurantId,
        @NotEmpty @Valid List<OrderItemRequest> items,
        @NotNull @DecimalMin("-90.0") @DecimalMax("90.0") @JsonAlias({"delivery_latitude", "delivery_lat", "lat"}) Double deliveryLatitude,
        @NotNull @DecimalMin("-180.0") @DecimalMax("180.0") @JsonAlias({"delivery_longitude", "delivery_lng", "lng"}) Double deliveryLongitude
) {
    public record OrderItemRequest(
            @NotBlank String name,
            @Min(1) int quantity,
            @NotNull @DecimalMin("0.00") @JsonAlias("unit_price") BigDecimal unitPrice
    ) {}
}
