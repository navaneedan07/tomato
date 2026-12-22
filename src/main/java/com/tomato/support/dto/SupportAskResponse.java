package com.tomato.support.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.tomato.operations.dto.DelayClassificationResult;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public record SupportAskResponse(
        String answer,
        @JsonProperty("order_id") UUID orderId,
        @JsonProperty("tools_called") List<String> toolsCalled,
        @JsonProperty("delay_classification") DelayClassificationResult delayClassification,
        @JsonProperty("order_data") Map<String, Object> orderData,
        boolean grounded,
        String source
) {}
