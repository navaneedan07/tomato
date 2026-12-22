package com.tomato.location.controller;

import com.tomato.location.dto.LocationUpdateRequest;
import com.tomato.location.service.LocationService;
import com.tomato.security.UserPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/riders")
@Tag(name = "Rider Location", description = "High-frequency rider location ingestion")
public class LocationController {

    private final LocationService locationService;

    public LocationController(LocationService locationService) {
        this.locationService = locationService;
    }

    @PostMapping("/{id}/location")
    @Operation(summary = "Ingest rider GPS ping (updates Redis GEO, heartbeat, and live tracking)")
    public ResponseEntity<Map<String, Object>> updateLocation(
            @PathVariable UUID id,
            @Valid @RequestBody LocationUpdateRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(locationService.ingestLocation(id, request, principal));
    }
}
