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
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import java.util.Map;
import java.util.stream.Collectors;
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
    private final JdbcTemplate db;
    private final ObjectMapper mapper;

    public DispatchEngineService(OrderRepository orderRepository,
                                 RiderRepository riderRepository,
                                 RiderOfferRepository offerRepository,
                                 LocationService locationService,
                                 DispatchPublisher dispatchPublisher,
                                 AppProperties properties,
                                 PlatformTransactionManager transactionManager, JdbcTemplate db, ObjectMapper mapper) {
        this.db = db;
        this.mapper = mapper;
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
        long start = System.nanoTime();
        Order order = orderRepository.findById(message.orderId()).orElse(null);
        if (order == null || order.getStatus() != OrderStatus.READY || order.getAssignedRiderId() != null) {
            return false;
        }

        if (offerRepository.findByOrderIdAndOfferStatus(order.getId(), OfferStatus.PENDING).isPresent()) {
            return false;
        }

        double expanded = Math.min(message.radiusKm() * 1.5, properties.getDispatch().getMaxRadiusKm());
        var nearby = locationService.findNearbyOnlineRiders(order.getPickupLatitude(), order.getPickupLongitude(),
                properties.getDispatch().isSurgeEnabled() ? expanded : message.radiusKm(), 512);
        var excluded = new HashSet<>(offerRepository.findDistinctRiderIdsByOrderId(order.getId(), Instant.now().minusSeconds(60)));
        var supply = nearby.isEmpty() ? Map.<UUID,Integer>of() :
                riderRepository.available(nearby.stream().map(NearbyRider::riderId).toList(), order.getId())
                        .stream().collect(Collectors.toMap(RiderRepository.Supply::getId, RiderRepository.Supply::getSlots));
        int x = cell(order.getPickupLatitude()), y = cell(order.getPickupLongitude());
        int free = nearby.stream().filter(r -> cell(r.latitude()) == x && cell(r.longitude()) == y)
                .mapToInt(r -> supply.getOrDefault(r.riderId(), 0)).sum();
        int waiting = db.queryForObject("""
                SELECT count(*) FROM orders o WHERE status='READY' AND assigned_rider_id IS NULL
                AND floor(pickup_latitude*20)=? AND floor(pickup_longitude*20)=?
                AND NOT EXISTS (SELECT 1 FROM rider_offers f WHERE f.order_id=o.id AND f.offer_status='PENDING')
                """, Integer.class, x, y);
        boolean surge = properties.getDispatch().isSurgeEnabled() && isSurge(waiting, free);
        double radius = surge ? expanded : message.radiusKm();
        var inRange = nearby.stream().filter(r -> r.distanceKm() <= radius).toList();
        var candidates = rankCandidates(inRange, excluded, order, supply.keySet());
        int rank = 0;
        for (Candidate choice : candidates) {
            var candidate = choice.rider();
            var decision = new Decision(x + "/" + y, waiting, free, surge, radius, inRange.size(), candidates.size(),
                    ++rank, candidate.distanceKm(), choice.route(), message.attempt(), (System.nanoTime() - start) / 1_000_000);
            ReservationResult result = reserveWithLockRetry(order.getId(), candidate.riderId(), decision);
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
            log.warn("Fast retries exhausted, scheduled recovery remains active for order={} after {} attempts", order.getId(), message.attempt());
        }
        return false;
    }

    static int cell(double degrees) { return (int) Math.floor(degrees * 20); }

    static boolean isSurge(int waiting, int free) {
        return waiting > 0 && (free == 0 || waiting >= 1.5 * free);
    }

    record Decision(String zone, int waiting, int free, boolean surge, double radiusKm, int nearby,
                    int eligible, int rank, double distanceKm, BatchRoute batch, int attempt, long rankingMs) {}

    record Candidate(NearbyRider rider, BatchRoute route) {
        double score() {
            return rider.distanceKm() - (route == null ? 0 : Math.min(0.5, route.savedKm()));
        }
    }

    List<Candidate> rankCandidates(List<NearbyRider> nearby, Set<UUID> excluded, Order order, Set<UUID> supply) {
        var eligible = nearby.stream().filter(r -> supply.contains(r.riderId()) && !excluded.contains(r.riderId())).toList();
        if (eligible.isEmpty()) return List.of();
        Map<UUID,List<Order>> active = properties.getDispatch().isBatchingEnabled()
                ? orderRepository.findByAssignedRiderIdInAndStatusIn(eligible.stream().map(NearbyRider::riderId).toList(),
                        List.of(OrderStatus.READY, OrderStatus.PICKED_UP)).stream()
                        .collect(Collectors.groupingBy(Order::getAssignedRiderId)) : Map.of();
        return eligible.stream().map(r -> {
            var jobs = active.getOrDefault(r.riderId(), List.of());
            BatchRoute route = jobs.size() == 1 ? BatchRoute.best(r, jobs.getFirst(), order,
                    properties.getDispatch().getBatchingMaxDetourKm(), properties.getTracking().getDefaultSpeedKmh()) : null;
            return new Candidate(r, route);
        }).sorted(Comparator.comparingDouble(Candidate::score)).toList();
    }

    private ReservationResult reserveWithLockRetry(UUID orderId, UUID riderId, Decision decision) {
        for (int attempt = 1; attempt <= MAX_LOCK_RETRIES; attempt++) {
            try {
                ReservationResult res = transactionTemplate.execute(status ->
                        tryReserveRiderAndCreateOffer(orderId, riderId, decision));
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
    private ReservationResult tryReserveRiderAndCreateOffer(UUID orderId, UUID riderId, Decision decision) {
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
        try {
            db.update("INSERT INTO dispatch_decisions(offer_id,order_id,details) VALUES (?,?,?::jsonb)",
                    offer.getId(), orderId, mapper.writeValueAsString(decision));
        } catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
            throw new IllegalStateException("Could not record dispatch decision", ex);
        }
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
