package com.tomato.offer.service;

import com.tomato.auth.entity.UserRole;
import com.tomato.common.exception.ConflictException;
import com.tomato.common.exception.ForbiddenException;
import com.tomato.common.exception.ResourceNotFoundException;
import com.tomato.config.AppProperties;
import com.tomato.dispatch.dto.DispatchMessage;
import com.tomato.dispatch.entity.AssignmentStatus;
import com.tomato.dispatch.entity.OrderAssignment;
import com.tomato.dispatch.repository.OrderAssignmentRepository;
import com.tomato.dispatch.service.DispatchPublisher;
import com.tomato.location.dto.RiderLocation;
import com.tomato.location.service.LocationService;
import com.tomato.offer.dto.RiderOffersResponse;
import com.tomato.offer.entity.OfferStatus;
import com.tomato.offer.entity.RiderOffer;
import com.tomato.offer.repository.RiderOfferRepository;
import com.tomato.order.entity.Order;
import com.tomato.order.entity.OrderStatus;
import com.tomato.order.repository.OrderRepository;
import com.tomato.rider.entity.Rider;
import com.tomato.rider.repository.RiderRepository;
import com.tomato.security.UserPrincipal;
import com.tomato.tracking.dto.TrackingEvent;
import com.tomato.tracking.service.EtaCalculator;
import com.tomato.tracking.service.TrackingEventPublisher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
public class OfferService {

    private static final Logger log = LoggerFactory.getLogger(OfferService.class);

    private final RiderOfferRepository offerRepository;
    private final OrderRepository orderRepository;
    private final RiderRepository riderRepository;
    private final OrderAssignmentRepository assignmentRepository;
    private final DispatchPublisher dispatchPublisher;
    private final LocationService locationService;
    private final EtaCalculator etaCalculator;
    private final TrackingEventPublisher trackingEventPublisher;
    private final AppProperties properties;

    public OfferService(RiderOfferRepository offerRepository,
                        OrderRepository orderRepository,
                        RiderRepository riderRepository,
                        OrderAssignmentRepository assignmentRepository,
                        DispatchPublisher dispatchPublisher,
                        LocationService locationService,
                        EtaCalculator etaCalculator,
                        TrackingEventPublisher trackingEventPublisher,
                        AppProperties properties) {
        this.offerRepository = offerRepository;
        this.orderRepository = orderRepository;
        this.riderRepository = riderRepository;
        this.assignmentRepository = assignmentRepository;
        this.dispatchPublisher = dispatchPublisher;
        this.locationService = locationService;
        this.etaCalculator = etaCalculator;
        this.trackingEventPublisher = trackingEventPublisher;
        this.properties = properties;
    }

    @Transactional(readOnly = true)
    public RiderOffersResponse getPendingOffers(UUID riderId, UserPrincipal actor) {
        verifyRiderAccess(riderId, actor);
        List<RiderOffersResponse.OfferSummary> items = offerRepository
                .findValidPendingByRiderId(riderId, Instant.now())
                .stream()
                .map(o -> new RiderOffersResponse.OfferSummary(o.getId(), o.getOrderId(), o.getExpiresAt()))
                .toList();
        return new RiderOffersResponse(items);
    }

    /**
     * Atomically converts a pending rider offer into an active order assignment.
     * Enforces canonical lock ordering: Order -> Rider -> Offer.
     */
    @Transactional
    public Map<String, Object> acceptOffer(UUID riderId, UUID offerId, UserPrincipal actor) {
        verifyRiderAccess(riderId, actor);

        var meta = offerRepository.findKeys(offerId)
                .orElseThrow(() -> new ResourceNotFoundException("Offer not found: " + offerId));

        if (!meta.getRiderId().equals(riderId)) {
            throw new ForbiddenException("Offer does not belong to this rider");
        }

        // Canonical lock order: Order -> Rider -> Offer
        Order order = orderRepository.findByIdForUpdate(meta.getOrderId())
                .orElseThrow(() -> new ResourceNotFoundException("Order not found: " + meta.getOrderId()));
        Rider rider = riderRepository.findByIdForUpdate(riderId)
                .orElseThrow(() -> new ResourceNotFoundException("Rider not found: " + riderId));
        RiderOffer offer = offerRepository.findByIdForUpdate(offerId)
                .orElseThrow(() -> new ResourceNotFoundException("Offer not found: " + offerId));

        Instant now = Instant.now();

        if (offer.getOfferStatus() == OfferStatus.EXPIRED || !now.isBefore(offer.getExpiresAt())) {
            throw new ConflictException("Offer has expired");
        }
        if (offer.getOfferStatus() != OfferStatus.PENDING) {
            throw new ConflictException("Offer is no longer pending (status: " + offer.getOfferStatus() + ")");
        }
        if (order.getStatus() != OrderStatus.READY || order.getAssignedRiderId() != null) {
            throw new ConflictException("Order is no longer available for assignment");
        }
        if (rider.getReservedOfferCount() <= 0) {
            throw new ConflictException("Rider capacity reservation is no longer valid");
        }

        offer.setOfferStatus(OfferStatus.ACCEPTED);
        offer.setRespondedAt(now);
        offerRepository.save(offer);

        rider.setReservedOfferCount(rider.getReservedOfferCount() - 1);
        rider.setActiveOrderCount(rider.getActiveOrderCount() + 1);
        rider.refreshAvailabilityAfterCountChange();
        riderRepository.save(rider);

        order.setAssignedRiderId(rider.getId());
        order.setUpdatedAt(now);
        orderRepository.save(order);

        OrderAssignment assignment = new OrderAssignment(
                UUID.randomUUID(),
                order.getId(),
                rider.getId(),
                now,
                AssignmentStatus.ACTIVE
        );
        try {
            assignmentRepository.saveAndFlush(assignment);
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException("Order has already been assigned to another rider");
        }

        // Publish live tracking update with newly assigned rider and baseline ETA
        publishAssignmentTrackingEvent(order, rider.getId(), now);

        log.info("Offer accepted: offerId={} orderId={} riderId={}", offerId, order.getId(), riderId);
        return Map.of(
                "status", "ACCEPTED",
                "offer_id", offer.getId().toString(),
                "order_id", order.getId().toString(),
                "rider_id", rider.getId().toString(),
                "assignment_id", assignment.getId().toString()
        );
    }

    @Transactional
    public Map<String, Object> rejectOffer(UUID riderId, UUID offerId, UserPrincipal actor) {
        verifyRiderAccess(riderId, actor);

        var meta = offerRepository.findKeys(offerId)
                .orElseThrow(() -> new ResourceNotFoundException("Offer not found: " + offerId));
        if (!meta.getRiderId().equals(riderId)) {
            throw new ForbiddenException("Offer does not belong to this rider");
        }

        // Canonical lock order: Order -> Rider -> Offer
        Order order = orderRepository.findByIdForUpdate(meta.getOrderId()).orElse(null);
        Rider rider = riderRepository.findByIdForUpdate(riderId).orElse(null);
        RiderOffer offer = offerRepository.findByIdForUpdate(offerId)
                .orElseThrow(() -> new ResourceNotFoundException("Offer not found: " + offerId));

        if (offer.getOfferStatus() != OfferStatus.PENDING) {
            throw new ConflictException("Offer is no longer pending");
        }

        Instant now = Instant.now();
        offer.setOfferStatus(OfferStatus.REJECTED);
        offer.setRespondedAt(now);
        offerRepository.save(offer);

        if (rider != null && rider.getReservedOfferCount() > 0) {
            rider.setReservedOfferCount(rider.getReservedOfferCount() - 1);
            rider.refreshAvailabilityAfterCountChange();
            riderRepository.save(rider);
        }

        if (order != null && order.getStatus() == OrderStatus.READY && order.getAssignedRiderId() == null) {
            dispatchPublisher.publishDispatch(new DispatchMessage(
                    order.getId(),
                    1,
                    properties.getDispatch().getInitialRadiusKm()
            ));
        }

        return Map.of(
                "status", "REJECTED",
                "offer_id", offer.getId().toString(),
                "order_id", meta.getOrderId().toString()
        );
    }

    private void verifyRiderAccess(UUID riderId, UserPrincipal actor) {
        if (actor.getRole() == UserRole.ADMIN) {
            return;
        }
        if (actor.getRole() != UserRole.RIDER || !riderId.equals(actor.getActorId())) {
            throw new ForbiddenException("Riders may only access their own offers");
        }
    }

    private void publishAssignmentTrackingEvent(Order order, UUID riderId, Instant now) {
        Double lat = null;
        Double lng = null;
        Optional<RiderLocation> loc = locationService.getRiderLocation(riderId);
        if (loc.isPresent()) {
            lat = loc.get().latitude();
            lng = loc.get().longitude();
        }
        Long eta = etaCalculator.calculateEtaSeconds(order, lat, lng);
        trackingEventPublisher.publish(new TrackingEvent(
                order.getId(),
                order.getStatus(),
                riderId,
                lat,
                lng,
                eta,
                now
        ));
    }
}
