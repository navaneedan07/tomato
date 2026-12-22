package com.tomato.location.dto;

import java.time.Instant;

public record RiderLocation(
        double latitude,
        double longitude,
        Instant timestamp
) {}
