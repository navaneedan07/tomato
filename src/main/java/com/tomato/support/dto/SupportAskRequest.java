package com.tomato.support.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

public record SupportAskRequest(
        @NotNull @JsonAlias("order_id") UUID orderId,
        @NotBlank @jakarta.validation.constraints.Size(max = 1000) @JsonAlias("message") String question
) {}
