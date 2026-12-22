package com.tomato.tracking.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomato.config.RedisConfig;
import com.tomato.tracking.dto.TrackingEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

@Service
public class TrackingEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(TrackingEventPublisher.class);

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;

    public TrackingEventPublisher(StringRedisTemplate redisTemplate, ObjectMapper objectMapper) {
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
    }

    public void publish(TrackingEvent event) {
        try {
            String payload = objectMapper.writeValueAsString(event);
            String channel = RedisConfig.TRACKING_CHANNEL_PREFIX + event.orderId();
            redisTemplate.convertAndSend(channel, payload);
        } catch (JsonProcessingException ex) {
            log.error("Failed to serialize tracking event for order {}", event.orderId(), ex);
        } catch (Exception ex) {
            log.warn("Failed to publish tracking event to Redis for order {}: {}", event.orderId(), ex.getMessage());
        }
    }
}
