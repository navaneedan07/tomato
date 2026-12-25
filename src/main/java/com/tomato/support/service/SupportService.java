package com.tomato.support.service;

import com.tomato.auth.entity.UserRole;
import com.tomato.common.exception.ForbiddenException;
import com.tomato.operations.dto.DelayClassificationResult;
import com.tomato.order.entity.Order;
import com.tomato.order.repository.OrderRepository;
import com.tomato.security.UserPrincipal;
import com.tomato.support.dto.SupportAskRequest;
import com.tomato.support.dto.SupportAskResponse;
import org.springframework.stereotype.Service;
import java.util.Locale;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
public class SupportService {

    private final OrderRepository orderRepository;
    private final SupportToolsService toolsService;
    private final LlmClient llmClient;
    private final io.micrometer.core.instrument.MeterRegistry meters;

    public SupportService(OrderRepository orderRepository,
                          SupportToolsService toolsService,
                          LlmClient llmClient, io.micrometer.core.instrument.MeterRegistry meters) {
        this.meters = meters;
        this.orderRepository = orderRepository;
        this.toolsService = toolsService;
        this.llmClient = llmClient;
    }

    public SupportAskResponse ask(SupportAskRequest request, UserPrincipal actor) {
        UUID orderId = request.orderId();
        Optional<Order> orderOpt = orderRepository.findById(orderId);

        if (orderOpt.isEmpty()) {
            return new SupportAskResponse(
                    "I could not find an order with ID " + orderId + ". Please verify your order ID.",
                    orderId,
                    List.of("getOrderStatus"),
                    null,
                    Map.of("found", false),
                    true,
                    "deterministic_fallback"
            );
        }

        Order order = orderOpt.get();
        if (actor.getRole() != UserRole.ADMIN) {
            if (actor.getRole() != UserRole.CUSTOMER || !order.getCustomerId().equals(actor.getActorId())) {
                throw new ForbiddenException("You can only ask support about your own orders");
            }
        }

        // The provider call runs outside a database transaction. Tools use only the ID checked above.
        Optional<List<String>> selection = llmClient.isConfigured()
                ? llmClient.selectTools(request.question()) : Optional.empty();
        var response = buildResponse(orderId, request.question(), selection);
        meters.counter("tomato.support.answers","source", selection.isPresent() ? "llm" : "fallback").increment();
        return response;
    }

    private SupportAskResponse buildResponse(UUID orderId, String question, Optional<List<String>> selection) {
        String q = question.toLowerCase(Locale.ROOT);
        List<String> requested = selection.orElse(List.of());
        boolean explain = requested.contains("classifyDelayReason") || q.contains("late")
                || q.contains("delay") || q.contains("why") || q.contains("slow");
        boolean track = selection.isEmpty() || requested.contains("getRiderLocation")
                || requested.contains("getOrderETA") || q.contains("where") || q.contains("eta");
        boolean history = selection.isEmpty() || requested.contains("getOrderTimeline");
        List<String> toolsCalled = new ArrayList<>();
        Map<String, Object> aggregated = new LinkedHashMap<>();
        Map<String, Object> status = toolsService.getOrderStatus(orderId);
        toolsCalled.add("getOrderStatus");
        aggregated.put("status", status);
        String state = String.valueOf(status.get("status"));
        StringBuilder answer = new StringBuilder("Your order is ").append(state)
                .append(". Payment status is ").append(status.get("payment_status")).append(". ");

        DelayClassificationResult delay = toolsService.classifyDelayReason(orderId);
        toolsCalled.add("classifyDelayReason");
        if (explain) answer.append(delay.summary()).append(" ");

        if (track && !state.equals("DELIVERED") && !state.equals("CANCELLED")) {
            var location = toolsService.getRiderLocation(orderId);
            toolsCalled.add("getRiderLocation");
            aggregated.put("rider_location", location);
            if (Boolean.TRUE.equals(location.get("available"))) {
                answer.append("Your rider was last seen at (").append(location.get("latitude"))
                        .append(", ").append(location.get("longitude")).append("). ");
            } else {
                answer.append(location.get("message")).append(". ");
            }
            var eta = toolsService.getOrderETA(orderId);
            toolsCalled.add("getOrderETA");
            aggregated.put("eta", eta);
            if (Boolean.TRUE.equals(eta.get("available"))) {
                answer.append("Estimated arrival in about ").append(eta.get("eta_minutes")).append(" min. ");
            } else {
                answer.append("An arrival estimate is not available yet. ");
            }
        }
        if (history) {
            var timeline = toolsService.getOrderTimeline(orderId);
            toolsCalled.add("getOrderTimeline");
            aggregated.put("timeline", timeline);
            if (requested.contains("getOrderTimeline") && timeline.get("events") instanceof List<?> events) {
                for (Object event : events) {
                    if (event instanceof Map<?, ?> row) {
                        answer.append(row.get("new_status")).append(" at ").append(row.get("timestamp")).append(". ");
                    }
                }
            }
        }
        return new SupportAskResponse(answer.toString().trim(), orderId, toolsCalled, delay,
                aggregated, true, selection.isPresent() ? "llm" : "deterministic_fallback");
    }
}
