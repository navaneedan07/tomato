package com.tomato.tracking.controller;

import com.tomato.security.UserPrincipal;
import com.tomato.tracking.service.TrackingSseService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.UUID;

@RestController
@RequestMapping("/api/orders")
@Tag(name = "Live Tracking", description = "Server-Sent Events (SSE) live order & rider tracking")
public class TrackingController {

    private final TrackingSseService trackingSseService;

    public TrackingController(TrackingSseService trackingSseService) {
        this.trackingSseService = trackingSseService;
    }

    @GetMapping(value = "/{id}/track", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @Operation(summary = "Subscribe to live SSE tracking updates for an order")
    public SseEmitter trackOrder(
            @PathVariable UUID id,
            @AuthenticationPrincipal UserPrincipal principal) {
        return trackingSseService.subscribe(id, principal);
    }
}
