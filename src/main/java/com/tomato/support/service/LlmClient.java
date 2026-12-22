package com.tomato.support.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomato.config.AppProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Groq selects the tools. Only the backend knows the authorized order and renders its facts.
 */
@Component
public class LlmClient {

    private static final Logger log = LoggerFactory.getLogger(LlmClient.class);

    private static final String SYSTEM_PROMPT = """
            Select the tools needed to answer the customer's question about their own order.
            For whereabouts, call getRiderLocation. For delays use classifyDelayReason.
            For history, call getOrderTimeline. For other questions call getOrderStatus.
            All tools take an empty object. Never supply IDs. Do not write an answer.
            """;

    private final AppProperties properties;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public LlmClient(AppProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(Math.max(3, properties.getAi().getTimeoutSeconds())))
                .build();
    }

    public boolean isConfigured() {
        String key = properties.getAi().getApiKey();
        return key != null && !key.isBlank();
    }

    public Optional<List<String>> selectTools(String question) {
        if (!isConfigured()) return Optional.empty();
        try {
            String input = question.replaceAll("(?i)[a-f0-9]{8}-(?:[a-f0-9]{4}-){3}[a-f0-9]{12}", "[order]");
            List<Map<String, Object>> messages = List.of(
                    Map.of("role", "system", "content", SYSTEM_PROMPT),
                    Map.of("role", "user", "content", input));
            var tools = buildToolSchemas();
            var calls = callChatCompletions(messages, tools).path("choices").path(0)
                    .path("message").path("tool_calls");
            if (!calls.isArray() || calls.isEmpty() || calls.size() > tools.size()) return Optional.empty();
            List<String> selected = new ArrayList<>();
            for (JsonNode call : calls) {
                JsonNode function = call.path("function");
                String name = function.path("name").asText();
                if (tools.stream().noneMatch(t -> name.equals(((Map<?, ?>) t.get("function")).get("name")))) {
                    return Optional.empty();
                }
                JsonNode args = objectMapper.readTree(function.path("arguments").asText("{}"));
                if (!args.isObject() || !args.isEmpty()) return Optional.empty();
                if (!selected.contains(name)) selected.add(name);
            }
            return Optional.of(selected);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } catch (Exception ex) {
            // Never log the provider response, credentials or customer question.
            log.warn("Groq support fallback ({})", ex.getClass().getSimpleName());
        }
        return Optional.empty();
    }

    private JsonNode callChatCompletions(List<Map<String, Object>> messages, List<Map<String, Object>> tools) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", properties.getAi().getModel());
        body.put("temperature", 0.0);
        body.put("messages", messages);
        body.put("tools", tools);
        body.put("tool_choice", "required");
        body.put("max_completion_tokens", 512);
        if (properties.getAi().getModel().startsWith("openai/gpt-oss-")) {
            body.put("reasoning_effort", "low");
        }

        String baseUrl = properties.getAi().getBaseUrl().replaceAll("/+$", "");
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + "/chat/completions"))
                .timeout(Duration.ofSeconds(properties.getAi().getTimeoutSeconds()))
                .header("Authorization", "Bearer " + properties.getAi().getApiKey())
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(body)))
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IllegalStateException("LLM HTTP " + response.statusCode());
        }
        return objectMapper.readTree(response.body());
    }

    private List<Map<String, Object>> buildToolSchemas() {
        return List.of(
                toolSchema("getOrderStatus", "Get the current status, payment status, total, and assigned rider of an order."),
                toolSchema("getRiderLocation", "Get the latest live GPS coordinates of the rider assigned to the order."),
                toolSchema("getOrderETA", "Get the estimated time of arrival in seconds/minutes for the order."),
                toolSchema("getOrderTimeline", "Get the chronological status transition timeline of the order."),
                toolSchema("classifyDelayReason", "Classify why an order may be delayed using actual timestamps and dispatch events.")
        );
    }

    private Map<String, Object> toolSchema(String name, String description) {
        return Map.of(
                "type", "function",
                "function", Map.of(
                        "name", name,
                        "description", description,
                        "parameters", Map.of(
                                "type", "object",
                                "properties", Map.of(),
                                "additionalProperties", false
                        )
                )
        );
    }
}
