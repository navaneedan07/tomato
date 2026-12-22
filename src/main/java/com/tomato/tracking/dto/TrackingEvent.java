package com.tomato.tracking.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.tomato.order.entity.OrderStatus;

import java.time.Instant;
import java.util.UUID;

public record TrackingEvent(
        @JsonProperty("order_id") UUID orderId,
        @JsonProperty("order_status") OrderStatus orderStatus,
        @JsonProperty("rider_id") UUID riderId,
        @JsonProperty("rider_latitude") Double riderLatitude,
        @JsonProperty("rider_longitude") Double riderLongitude,
        @JsonProperty("eta_seconds") Long etaSeconds,
        @JsonProperty("event_timestamp") Instant eventTimestamp
) {}
