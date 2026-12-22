package com.tomato.operations.dto;

import java.util.Map;

public record DelayClassificationResult(
        DelayCategory category,
        String summary,
        Map<String, Object> evidence
) {}
