package com.tomato.offer.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record RiderOffersResponse(
        List<OfferSummary> offers
) {
    public record OfferSummary(
            @JsonProperty("offer_id") UUID offerId,
            @JsonProperty("order_id") UUID orderId,
            @JsonProperty("expires_at") Instant expiresAt
    ) {}
}
