package com.tomato.location.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;

public record LocationUpdateRequest(
        @NotNull @DecimalMin("-90.0") @DecimalMax("90.0") @JsonAlias("lat") Double latitude,
        @NotNull @DecimalMin("-180.0") @DecimalMax("180.0") @JsonAlias("lng") Double longitude,
        Instant timestamp
) {}
