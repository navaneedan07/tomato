package com.tomato.order.controller;

import com.tomato.order.dto.CreateOrderRequest;
import com.tomato.order.dto.OrderResponse;
import com.tomato.order.dto.UpdateOrderStatusRequest;
import com.tomato.order.service.OrderService;
import com.tomato.order.state.OrderStateMachine;
import com.tomato.security.UserPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/orders")
@Tag(name = "Orders", description = "Order creation, status transitions, and retrieval")
public class OrderController {

    private final OrderService orderService;
    private final OrderStateMachine orderStateMachine;

    public OrderController(OrderService orderService, OrderStateMachine orderStateMachine) {
        this.orderService = orderService;
        this.orderStateMachine = orderStateMachine;
    }

    @PostMapping
    @Operation(summary = "Create a new order (idempotent via Idempotency-Key header)")
    public ResponseEntity<OrderResponse> createOrder(
            @RequestHeader(name = "Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody CreateOrderRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        OrderService.CreateOrderResult result = orderService.createOrder(request, idempotencyKey, principal);
        HttpStatus status = result.created() ? HttpStatus.CREATED : HttpStatus.OK;
        return ResponseEntity.status(status).body(result.response());
    }

    @PostMapping("/{id}/status")
    @Operation(summary = "Transition an order to a new status")
    public ResponseEntity<OrderResponse> updateStatus(
            @PathVariable UUID id,
            @Valid @RequestBody UpdateOrderStatusRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(orderStateMachine.transition(id, request.status(), principal));
    }

    @GetMapping
    @Operation(summary = "List orders scoped to the authenticated actor's role")
    public ResponseEntity<java.util.List<OrderResponse>> listOrders(
            @org.springframework.web.bind.annotation.RequestParam(name = "status", required = false) com.tomato.order.entity.OrderStatus status,
            @org.springframework.web.bind.annotation.RequestParam(defaultValue = "0") int page,
            @org.springframework.web.bind.annotation.RequestParam(defaultValue = "200") int size,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(orderService.listOrders(status, principal, page, size));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get order details (requires ownership or admin role)")
    public ResponseEntity<OrderResponse> getOrder(
            @PathVariable UUID id,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(orderService.getOrder(id, principal));
    }

    @GetMapping("/{id}/timeline")
    @Operation(summary = "Get chronological status transition timeline for an order")
    public ResponseEntity<java.util.List<java.util.Map<String, Object>>> getTimeline(
            @PathVariable UUID id,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(orderService.getOrderTimeline(id, principal));
    }
}
