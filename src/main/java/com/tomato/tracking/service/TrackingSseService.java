package com.tomato.tracking.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomato.common.exception.ResourceNotFoundException;
import com.tomato.config.AppProperties;
import com.tomato.config.RedisConfig;
import com.tomato.location.dto.RiderLocation;
import com.tomato.location.service.LocationService;
import com.tomato.order.entity.Order;
import com.tomato.order.repository.OrderRepository;
import com.tomato.order.service.OrderService;
import com.tomato.security.UserPrincipal;
import com.tomato.tracking.dto.TrackingEvent;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.data.redis.listener.PatternTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

@Service
public class TrackingSseService implements MessageListener {

    private static final Logger log = LoggerFactory.getLogger(TrackingSseService.class);

    private final OrderRepository orderRepository;
    private final OrderService orderService;
    private final LocationService locationService;
    private final EtaCalculator etaCalculator;
    private final RedisMessageListenerContainer listenerContainer;
    private final ObjectMapper objectMapper;
    private final AppProperties properties;

    private final Map<UUID, CopyOnWriteArrayList<SseEmitter>> subscriptions = new ConcurrentHashMap<>();

    public TrackingSseService(OrderRepository orderRepository,
                              OrderService orderService,
                              LocationService locationService,
                              EtaCalculator etaCalculator,
                              RedisMessageListenerContainer listenerContainer,
                              ObjectMapper objectMapper,
                              AppProperties properties) {
        this.orderRepository = orderRepository;
        this.orderService = orderService;
        this.locationService = locationService;
        this.etaCalculator = etaCalculator;
        this.listenerContainer = listenerContainer;
        this.objectMapper = objectMapper;
        this.properties = properties;
    }

    @PostConstruct
    public void subscribeToRedisTrackingEvents() {
        listenerContainer.addMessageListener(this, new PatternTopic(RedisConfig.TRACKING_CHANNEL_PATTERN));
    }

    public SseEmitter subscribe(UUID orderId, UserPrincipal actor) {
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found: " + orderId));
        orderService.validateReadAccess(order, actor);

        SseEmitter emitter = new SseEmitter(properties.getTracking().getEmitterTimeoutMs());
        subscriptions.computeIfAbsent(orderId, k -> new CopyOnWriteArrayList<>()).add(emitter);

        Runnable cleanup = () -> removeEmitter(orderId, emitter);
        emitter.onCompletion(cleanup);
        emitter.onTimeout(() -> {
            emitter.complete();
            cleanup.run();
        });
        emitter.onError(e -> cleanup.run());

        // Send initial state snapshot immediately upon subscription
        TrackingEvent snapshot = buildCurrentSnapshot(order);
        sendToEmitter(orderId, emitter, "tracking", snapshot);
        return emitter;
    }

    @Override
    public void onMessage(Message message, byte[] pattern) {
        try {
            String json = new String(message.getBody(), StandardCharsets.UTF_8);
            TrackingEvent event = objectMapper.readValue(json, TrackingEvent.class);
            broadcast(event);
        } catch (Exception ex) {
            log.warn("Failed to process Redis tracking message: {}", ex.getMessage());
        }
    }

    public void broadcast(TrackingEvent event) {
        List<SseEmitter> emitters = subscriptions.get(event.orderId());
        if (emitters == null || emitters.isEmpty()) {
            return;
        }
        for (SseEmitter emitter : emitters) {
            sendToEmitter(event.orderId(), emitter, "tracking", event);
        }
    }

    @Scheduled(fixedDelayString = "${tomato.tracking.heartbeat-interval-ms:15000}")
    public void sendHeartbeats() {
        if (subscriptions.isEmpty()) {
            return;
        }
        Map<String, Object> hb = Map.of("timestamp", Instant.now().toString());
        subscriptions.forEach((orderId, emitters) -> {
            for (SseEmitter emitter : emitters) {
                sendToEmitter(orderId, emitter, "heartbeat", hb);
            }
        });
    }

    public int activeCount() {
        return subscriptions.values().stream().mapToInt(List::size).sum();
    }

    public int activeSubscriptionCount(UUID orderId) {
        List<SseEmitter> list = subscriptions.get(orderId);
        return list != null ? list.size() : 0;
    }

    private TrackingEvent buildCurrentSnapshot(Order order) {
        Double lat = null;
        Double lng = null;
        if (order.getAssignedRiderId() != null) {
            Optional<RiderLocation> loc = locationService.getRiderLocation(order.getAssignedRiderId());
            if (loc.isPresent()) {
                lat = loc.get().latitude();
                lng = loc.get().longitude();
            }
        }
        Long eta = etaCalculator.calculateEtaSeconds(order, lat, lng);
        return new TrackingEvent(
                order.getId(),
                order.getStatus(),
                order.getAssignedRiderId(),
                lat,
                lng,
                eta,
                Instant.now()
        );
    }

    private void sendToEmitter(UUID orderId, SseEmitter emitter, String eventName, Object data) {
        try {
            emitter.send(SseEmitter.event()
                    .name(eventName)
                    .data(data, MediaType.APPLICATION_JSON));
        } catch (IOException | IllegalStateException ex) {
            removeEmitter(orderId, emitter);
        }
    }

    private void removeEmitter(UUID orderId, SseEmitter emitter) {
        CopyOnWriteArrayList<SseEmitter> list = subscriptions.get(orderId);
        if (list != null) {
            list.remove(emitter);
            if (list.isEmpty()) {
                subscriptions.remove(orderId, list);
            }
        }
    }
}
