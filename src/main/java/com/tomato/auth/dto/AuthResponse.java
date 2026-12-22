package com.tomato.auth.dto;

import com.tomato.auth.entity.UserRole;

import java.util.UUID;

public record AuthResponse(
        String token,
        String tokenType,
        long expiresInSeconds,
        UUID userId,
        UUID actorId,
        String email,
        UserRole role
) {}
