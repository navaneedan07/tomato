package com.tomato.dispatch.dto;

import java.util.UUID;

public record DispatchMessage(
        UUID orderId,
        int attempt,
        double radiusKm
) {}
