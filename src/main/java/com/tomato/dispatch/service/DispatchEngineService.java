package com.tomato.dispatch.service;

import com.tomato.config.AppProperties;
import com.tomato.dispatch.dto.DispatchMessage;
import com.tomato.location.dto.NearbyRider;
import com.tomato.location.service.LocationService;
import com.tomato.offer.entity.OfferStatus;
import com.tomato.offer.entity.RiderOffer;
import com.tomato.offer.repository.RiderOfferRepository;
import com.tomato.order.entity.Order;
import com.tomato.order.entity.OrderStatus;
import com.tomato.order.repository.OrderRepository;
import com.tomato.rider.entity.Rider;
import com.tomato.rider.entity.RiderAvailabilityStatus;
import com.tomato.rider.repository.RiderRepository;
import com.tomato.tracking.service.EtaCalculator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
public class DispatchEngineService {

    private static final Logger log = LoggerFactory.getLogger(DispatchEngineService.class);
    private static final int MAX_LOCK_RETRIES = 3;

    private final OrderRepository orderRepository;
    private final RiderRepository riderRepository;
    private final RiderOfferRepository offerRepository;
    private final LocationService locationService;
    private final DispatchPublisher dispatchPublisher;
    private final AppProperties properties;
    private final TransactionTemplate transactionTemplate;

    public DispatchEngineService(OrderRepository orderRepository,
                                 RiderRepository riderRepository,
                                 RiderOfferRepository offerRepository,
                                 LocationService locationService,
                                 DispatchPublisher dispatchPublisher,
                                 AppProperties properties,
                                 PlatformTransactionManager transactionManager) {
        this.orderRepository = orderRepository;
        this.riderRepository = riderRepository;
        this.offerRepository = offerRepository;
        this.locationService = locationService;
        this.dispatchPublisher = dispatchPublisher;
        this.properties = properties;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    public enum ReservationResult {
        OFFER_CREATED,
        ORDER_ALREADY_HANDLED,
        RIDER_UNAVAILABLE
    }

    public boolean dispatchOrder(DispatchMessage message) {
        Order order = orderRepository.findById(message.orderId()).orElse(null);
        if (order == null || order.getStatus() != OrderStatus.READY || order.getAssignedRiderId() != null) {
            return false;
        }

        if (offerRepository.findByOrderIdAndOfferStatus(order.getId(), OfferStatus.PENDING).isPresent()) {
            return false;
        }

        double effectiveRadius = computeEffectiveRadius(message.radiusKm());
        List<NearbyRider> nearby = locationService.findNearbyOnlineRiders(
                order.getPickupLatitude(), order.getPickupLongitude(), effectiveRadius, 512);

        Set<UUID> alreadyOffered = new HashSet<>(offerRepository.findDistinctRiderIdsByOrderId(order.getId()));
        List<NearbyRider> candidates = rankCandidates(nearby, alreadyOffered, order);

        for (NearbyRider candidate : candidates) {
            ReservationResult result = reserveWithLockRetry(order.getId(), candidate.riderId());
            if (result == ReservationResult.OFFER_CREATED) {
                log.info("Created offer for order={} rider={} distanceKm={}",
                        order.getId(), candidate.riderId(), String.format("%.2f", candidate.distanceKm()));
                return true;
            }
            if (result == ReservationResult.ORDER_ALREADY_HANDLED) {
                return false;
            }
        }

        // No eligible rider found in current pass -> schedule bounded retry with expanded radius
        if (message.attempt() < properties.getDispatch().getMaxRetries()) {
            double nextRadius = Math.min(
                    properties.getDispatch().getMaxRadiusKm(),
                    message.radiusKm() + properties.getDispatch().getRadiusStepKm()
            );
            DispatchMessage retryMsg = new DispatchMessage(order.getId(), message.attempt() + 1, nextRadius);
            log.info("No available rider for order={} on attempt {}; scheduling retry with radius={}km",
                    order.getId(), message.attempt(), nextRadius);
            dispatchPublisher.publishRetry(retryMsg);
        } else {
            log.warn("Dispatch retries exhausted for order={} after {} attempts", order.getId(), message.attempt());
        }
        return false;
    }

    private double computeEffectiveRadius(double requestedRadiusKm) {
        if (!properties.getDispatch().isSurgeEnabled()) {
            return requestedRadiusKm;
        }
        long onlineRiders = Math.max(1L, locationService.countOnlineRiders());
        long readyOrders = orderRepository.countByStatusAndAssignedRiderIdIsNull(OrderStatus.READY);
        double demandSupplyRatio = (double) readyOrders / onlineRiders;
        if (demandSupplyRatio >= 1.5) {
            return Math.min(properties.getDispatch().getMaxRadiusKm(), requestedRadiusKm * 1.5);
        }
        return requestedRadiusKm;
    }

    // Snapshot only. Reservation rechecks capacity and order state under row locks.
    List<NearbyRider> rankCandidates(List<NearbyRider> nearby, Set<UUID> alreadyOffered, Order order) {
        List<UUID> ids = nearby.stream().map(NearbyRider::riderId)
                .filter(id -> !alreadyOffered.contains(id)).toList();
        if (ids.isEmpty()) return List.of();

        Set<UUID> available = new HashSet<>(riderRepository.findAvailableIds(ids));
        if (available.isEmpty()) return List.of();

        Set<UUID> matchingRoutes = new HashSet<>();
        if (properties.getDispatch().isBatchingEnabled()) {
            for (Order active : orderRepository.findByAssignedRiderIdInAndStatusIn(
                    available, List.of(OrderStatus.READY, OrderStatus.PICKED_UP))) {
                if (sharesRoute(active, order)) matchingRoutes.add(active.getAssignedRiderId());
            }
        }

        return nearby.stream().filter(r -> available.contains(r.riderId()))
                .sorted(Comparator.comparingDouble(r -> matchingRoutes.contains(r.riderId())
                        ? Math.max(0, r.distanceKm() - 0.5) : r.distanceKm()))
                .toList();
    }

    private boolean sharesRoute(Order active, Order order) {
        double limit = properties.getDispatch().getBatchingMaxDetourKm();
        return EtaCalculator.haversineKm(active.getPickupLatitude(), active.getPickupLongitude(),
                order.getPickupLatitude(), order.getPickupLongitude()) <= limit
                && EtaCalculator.haversineKm(active.getDeliveryLatitude(), active.getDeliveryLongitude(),
                order.getDeliveryLatitude(), order.getDeliveryLongitude()) <= limit;
    }

    private ReservationResult reserveWithLockRetry(UUID orderId, UUID riderId) {
        for (int attempt = 1; attempt <= MAX_LOCK_RETRIES; attempt++) {
            try {
                ReservationResult res = transactionTemplate.execute(status ->
                        tryReserveRiderAndCreateOffer(orderId, riderId));
                return res != null ? res : ReservationResult.RIDER_UNAVAILABLE;
            } catch (DataIntegrityViolationException ex) {
                // Partial unique index uq_rider_offers_pending_order or chk_rider_capacity_bound triggered
                if (offerRepository.findByOrderIdAndOfferStatus(orderId, OfferStatus.PENDING).isPresent()) {
                    return ReservationResult.ORDER_ALREADY_HANDLED;
                }
                return ReservationResult.RIDER_UNAVAILABLE;
            } catch (PessimisticLockingFailureException ex) {
                if (attempt == MAX_LOCK_RETRIES) {
                    log.warn("Lock contention persisted while reserving rider={} for order={}", riderId, orderId);
                    return ReservationResult.RIDER_UNAVAILABLE;
                }
                sleepBackoff(attempt);
            }
        }
        return ReservationResult.RIDER_UNAVAILABLE;
    }

    /**
     * Canonical lock order: Order -> Rider.
     * Reserves one capacity slot on the rider and creates a 30-second PENDING offer atomically.
     */
    private ReservationResult tryReserveRiderAndCreateOffer(UUID orderId, UUID riderId) {
        Order order = orderRepository.findByIdForUpdate(orderId).orElse(null);
        if (order == null || order.getStatus() != OrderStatus.READY || order.getAssignedRiderId() != null) {
            return ReservationResult.ORDER_ALREADY_HANDLED;
        }

        if (offerRepository.findByOrderIdAndOfferStatus(orderId, OfferStatus.PENDING).isPresent()) {
            return ReservationResult.ORDER_ALREADY_HANDLED;
        }

        Rider rider = riderRepository.findByIdForUpdate(riderId).orElse(null);
        if (rider == null
                || rider.getAvailabilityStatus() == RiderAvailabilityStatus.OFFLINE
                || !rider.hasAvailableCapacity()) {
            return ReservationResult.RIDER_UNAVAILABLE;
        }

        Instant now = Instant.now();
        Instant expiresAt = now.plusSeconds(properties.getDispatch().getOfferTtlSeconds());

        rider.setReservedOfferCount(rider.getReservedOfferCount() + 1);
        rider.refreshAvailabilityAfterCountChange();
        riderRepository.save(rider);

        RiderOffer offer = new RiderOffer(
                UUID.randomUUID(),
                orderId,
                riderId,
                OfferStatus.PENDING,
                expiresAt,
                now
        );
        offerRepository.saveAndFlush(offer);
        return ReservationResult.OFFER_CREATED;
    }

    private void sleepBackoff(int attempt) {
        try {
            Thread.sleep(25L * attempt);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        }
    }
}
