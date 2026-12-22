package com.tomato.location.dto;

import java.util.UUID;

public record NearbyRider(
        UUID riderId,
        double distanceKm,
        double latitude,
        double longitude
) {}
