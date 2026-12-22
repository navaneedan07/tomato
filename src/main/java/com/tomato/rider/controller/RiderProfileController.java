package com.tomato.rider.controller;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.tomato.auth.entity.UserRole;
import com.tomato.common.exception.ForbiddenException;
import com.tomato.common.exception.ResourceNotFoundException;
import com.tomato.location.dto.RiderLocation;
import com.tomato.location.service.LocationService;
import com.tomato.rider.entity.Rider;
import com.tomato.rider.entity.RiderAvailabilityStatus;
import com.tomato.rider.repository.RiderRepository;
import com.tomato.security.UserPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@RestController
@RequestMapping("/api/riders")
@Tag(name = "Riders", description = "Rider profile and live status")
public class RiderProfileController {

    private final RiderRepository riderRepository;
    private final LocationService locationService;

    public RiderProfileController(RiderRepository riderRepository, LocationService locationService) {
        this.riderRepository = riderRepository;
        this.locationService = locationService;
    }

    public record RiderProfileResponse(
            UUID id,
            String name,
            int capacity,
            @JsonProperty("active_order_count") int activeOrderCount,
            @JsonProperty("reserved_offer_count") int reservedOfferCount,
            @JsonProperty("availability_status") RiderAvailabilityStatus availabilityStatus,
            boolean online,
            Double latitude,
            Double longitude,
            @JsonProperty("last_location_at") Instant lastLocationAt
    ) {}

    @GetMapping("/{id}/profile")
    @Operation(summary = "Get rider capacity, availability, and latest Redis location")
    public ResponseEntity<RiderProfileResponse> getProfile(
            @PathVariable UUID id,
            @AuthenticationPrincipal UserPrincipal principal) {
        if (principal.getRole() != UserRole.ADMIN) {
            if (principal.getRole() != UserRole.RIDER || !id.equals(principal.getActorId())) {
                throw new ForbiddenException("Riders may only view their own profile");
            }
        }
        Rider rider = riderRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Rider not found: " + id));
        Optional<RiderLocation> loc = locationService.getRiderLocation(id);
        boolean online = locationService.isRiderOnline(id);

        return ResponseEntity.ok(new RiderProfileResponse(
                rider.getId(),
                rider.getName(),
                rider.getCapacity(),
                rider.getActiveOrderCount(),
                rider.getReservedOfferCount(),
                rider.getAvailabilityStatus(),
                online,
                loc.map(RiderLocation::latitude).orElse(null),
                loc.map(RiderLocation::longitude).orElse(null),
                loc.map(RiderLocation::timestamp).orElse(rider.getLastLocationAt())
        ));
    }
}
