package com.tomato.evaluation.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public record EvalActorsRequest(
        @Min(0) @Max(500) int riders,
        @Min(0) @Max(100) int restaurants,
        @Min(0) @Max(500) int customers,
        @NotNull @Valid Coordinates near,
        @Min(1) @Max(10) @JsonAlias("riderCapacity") Integer rider_capacity
) {
    public record Coordinates(
            @NotNull @DecimalMin("-90.0") @DecimalMax("90.0") @JsonAlias("latitude") Double lat,
            @NotNull @DecimalMin("-180.0") @DecimalMax("180.0") @JsonAlias("longitude") Double lng
    ) {}

    public int effectiveRiderCapacity() {
        return rider_capacity != null ? rider_capacity : 2;
    }
}
