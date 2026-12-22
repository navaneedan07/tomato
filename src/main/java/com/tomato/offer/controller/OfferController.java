package com.tomato.offer.controller;

import com.tomato.offer.dto.RiderOffersResponse;
import com.tomato.offer.service.OfferService;
import com.tomato.security.UserPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/riders")
@Tag(name = "Rider Offers", description = "View, accept, and reject dispatch offers")
public class OfferController {

    private final OfferService offerService;

    public OfferController(OfferService offerService) {
        this.offerService = offerService;
    }

    @GetMapping("/{id}/offers")
    @Operation(summary = "List active pending offers for the authenticated rider")
    public ResponseEntity<RiderOffersResponse> getOffers(
            @PathVariable UUID id,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(offerService.getPendingOffers(id, principal));
    }

    @PostMapping("/{id}/offers/{offerId}/accept")
    @Operation(summary = "Accept a pending offer atomically (returns 409 if expired or already assigned)")
    public ResponseEntity<Map<String, Object>> acceptOffer(
            @PathVariable UUID id,
            @PathVariable UUID offerId,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(offerService.acceptOffer(id, offerId, principal));
    }

    @PostMapping("/{id}/offers/{offerId}/reject")
    @Operation(summary = "Reject a pending offer and trigger re-dispatch to the next rider")
    public ResponseEntity<Map<String, Object>> rejectOffer(
            @PathVariable UUID id,
            @PathVariable UUID offerId,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(offerService.rejectOffer(id, offerId, principal));
    }
}
