package com.tomato.order.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomato.dispatch.dto.DispatchMessage;
import com.tomato.dispatch.service.DispatchPublisher;
import com.tomato.location.dto.RiderLocation;
import com.tomato.location.service.LocationService;
import com.tomato.order.entity.Order;
import com.tomato.order.entity.OutboxEvent;
import com.tomato.order.repository.OrderRepository;
import com.tomato.order.repository.OutboxEventRepository;
import com.tomato.tracking.dto.TrackingEvent;
import com.tomato.tracking.service.EtaCalculator;
import com.tomato.tracking.service.TrackingEventPublisher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Component
@org.springframework.context.annotation.Profile("!api")
public class OutboxPublisher {

    private static final Logger log = LoggerFactory.getLogger(OutboxPublisher.class);

    private final OutboxEventRepository outboxEventRepository;
    private final OrderRepository orderRepository;
    private final DispatchPublisher dispatchPublisher;
    private final LocationService locationService;
    private final EtaCalculator etaCalculator;
    private final TrackingEventPublisher trackingEventPublisher;
    private final ObjectMapper objectMapper;

    public OutboxPublisher(OutboxEventRepository outboxEventRepository,
                           OrderRepository orderRepository,
                           DispatchPublisher dispatchPublisher,
                           LocationService locationService,
                           EtaCalculator etaCalculator,
                           TrackingEventPublisher trackingEventPublisher,
                           ObjectMapper objectMapper) {
        this.outboxEventRepository = outboxEventRepository;
        this.orderRepository = orderRepository;
        this.dispatchPublisher = dispatchPublisher;
        this.locationService = locationService;
        this.etaCalculator = etaCalculator;
        this.trackingEventPublisher = trackingEventPublisher;
        this.objectMapper = objectMapper;
    }

    @Scheduled(fixedDelayString = "200")
    @Transactional
    public void publishPendingEvents() {
        List<OutboxEvent> batch = outboxEventRepository.claimUnpublishedBatch(50);
        if (batch.isEmpty()) {
            return;
        }

        Instant now = Instant.now();
        for (OutboxEvent event : batch) {
            try {
                if ("ORDER_READY".equals(event.getEventType())) {
                    DispatchMessage msg = objectMapper.readValue(event.getPayload(), DispatchMessage.class);
                    dispatchPublisher.publishDispatch(msg);
                } else if ("ORDER_STATUS_CHANGED".equals(event.getEventType())) {
                    publishTrackingStatusUpdate(event);
                }
                event.setPublishedAt(now);
                outboxEventRepository.save(event);
            } catch (Exception ex) {
                log.warn("Failed to publish outbox event {} ({}): {}", event.getId(), event.getEventType(), ex.getMessage());
            }
        }
    }

    private void publishTrackingStatusUpdate(OutboxEvent event) {
        Order order = orderRepository.findById(event.getAggregateId()).orElse(null);
        if (order == null) {
            return;
        }
        Double riderLat = null;
        Double riderLng = null;
        if (order.getAssignedRiderId() != null) {
            Optional<RiderLocation> loc = locationService.getRiderLocation(order.getAssignedRiderId());
            if (loc.isPresent()) {
                riderLat = loc.get().latitude();
                riderLng = loc.get().longitude();
            }
        }
        Long eta = etaCalculator.calculateEtaSeconds(order, riderLat, riderLng);
        trackingEventPublisher.publish(new TrackingEvent(
                order.getId(),
                order.getStatus(),
                order.getAssignedRiderId(),
                riderLat,
                riderLng,
                eta,
                Instant.now()
        ));
    }
}
