package com.tomato.payment.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.util.UUID;

public record PaymentWebhookPayload(
        @NotBlank String id,
        @NotBlank String type,
        @NotNull @Valid PaymentData data
) {
    public record PaymentData(
            @NotNull @JsonAlias("orderId") UUID order_id,
            @NotNull BigDecimal amount
    ) {}
}
