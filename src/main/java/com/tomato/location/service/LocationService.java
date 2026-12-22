package com.tomato.location.service;

import com.tomato.auth.entity.UserRole;
import com.tomato.common.exception.ConflictException;
import com.tomato.common.exception.ForbiddenException;
import com.tomato.common.exception.ResourceNotFoundException;
import com.tomato.config.AppProperties;
import com.tomato.location.dto.LocationUpdateRequest;
import com.tomato.location.dto.NearbyRider;
import com.tomato.location.dto.RiderLocation;
import com.tomato.order.entity.Order;
import com.tomato.order.entity.OrderStatus;
import com.tomato.order.repository.OrderRepository;
import com.tomato.rider.repository.RiderRepository;
import com.tomato.security.UserPrincipal;
import com.tomato.tracking.dto.TrackingEvent;
import com.tomato.tracking.service.EtaCalculator;
import com.tomato.tracking.service.TrackingEventPublisher;
import org.springframework.data.geo.Circle;
import org.springframework.data.geo.Distance;
import org.springframework.data.geo.GeoResult;
import org.springframework.data.geo.GeoResults;
import org.springframework.data.geo.Metrics;
import org.springframework.data.geo.Point;
import org.springframework.data.redis.connection.RedisGeoCommands;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import org.springframework.data.redis.core.script.RedisScript;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Service
public class LocationService {

    public static final String GEO_KEY = "riders:geo:online";
    public static final String HEARTBEATS_ZSET = "riders:heartbeats";
    private static final String META_PREFIX = "rider:meta:";

    // A concurrent older ping must never overwrite the newer coordinates.
    // Return the previous DB sync time so steady-state pings need a single Redis call.
    private static final RedisScript<Long> STORE_PING = RedisScript.of("""
            local last = redis.call('HGET', KEYS[3], 'ts')
            if last and tonumber(last) > tonumber(ARGV[4]) then return -1 end
            redis.call('GEOADD', KEYS[1], ARGV[2], ARGV[3], ARGV[1])
            redis.call('ZADD', KEYS[2], ARGV[5], ARGV[1])
            redis.call('HSET', KEYS[3], 'lat', ARGV[3], 'lng', ARGV[2], 'ts', ARGV[4])
            redis.call('EXPIRE', KEYS[3], 7200)
            return tonumber(redis.call('HGET', KEYS[3], 'dbSync') or '0')
            """, Long.class);

    private final StringRedisTemplate redisTemplate;
    private final RiderRepository riderRepository;
    private final OrderRepository orderRepository;
    private final EtaCalculator etaCalculator;
    private final TrackingEventPublisher trackingEventPublisher;
    private final AppProperties properties;

    public LocationService(StringRedisTemplate redisTemplate,
                           RiderRepository riderRepository,
                           OrderRepository orderRepository,
                           EtaCalculator etaCalculator,
                           TrackingEventPublisher trackingEventPublisher,
                           AppProperties properties) {
        this.redisTemplate = redisTemplate;
        this.riderRepository = riderRepository;
        this.orderRepository = orderRepository;
        this.etaCalculator = etaCalculator;
        this.trackingEventPublisher = trackingEventPublisher;
        this.properties = properties;
    }

    @Transactional
    public Map<String, Object> ingestLocation(UUID riderId, LocationUpdateRequest request, UserPrincipal actor) {
        if (actor.getRole() != UserRole.ADMIN) {
            if (actor.getRole() != UserRole.RIDER || !riderId.equals(actor.getActorId())) {
                throw new ForbiddenException("Riders may only update their own location");
            }
        }

        if (!riderRepository.existsById(riderId)) {
            throw new ResourceNotFoundException("Rider not found: " + riderId);
        }

        Instant pingTime = request.timestamp() != null ? request.timestamp() : Instant.now();
        long pingMillis = pingTime.toEpochMilli();
        String metaKey = META_PREFIX + riderId;

        long nowMillis = Instant.now().toEpochMilli();
        long lastSync = storeRiderLocationInRedis(riderId, request.latitude(), request.longitude(), pingMillis, nowMillis);
        boolean shouldSyncDb = nowMillis - lastSync >= properties.getLocation().getDbSyncIntervalSeconds() * 1000L;

        if (shouldSyncDb) {
            riderRepository.touchLocationAndMarkOnline(riderId, pingTime);
            redisTemplate.opsForHash().put(metaKey, "dbSync", String.valueOf(nowMillis));
        }

        // Notify live tracking subscribers for all active orders assigned to this rider
        List<Order> activeOrders = orderRepository.findByAssignedRiderIdAndStatusIn(
                riderId, List.of(OrderStatus.READY, OrderStatus.PICKED_UP));
        for (Order order : activeOrders) {
            Long etaSeconds = etaCalculator.calculateEtaSeconds(order, request.latitude(), request.longitude());
            trackingEventPublisher.publish(new TrackingEvent(
                    order.getId(),
                    order.getStatus(),
                    riderId,
                    request.latitude(),
                    request.longitude(),
                    etaSeconds,
                    Instant.now()
            ));
        }

        return Map.of(
                "status", "updated",
                "rider_id", riderId.toString(),
                "latitude", request.latitude(),
                "longitude", request.longitude(),
                "timestamp", pingTime.toString()
        );
    }

    public void seedOnlineRiderLocation(UUID riderId, double latitude, double longitude, Instant now) {
        long nowMillis = now.toEpochMilli();
        storeRiderLocationInRedis(riderId, latitude, longitude, nowMillis, nowMillis);
        redisTemplate.opsForHash().put(META_PREFIX + riderId, "dbSync", String.valueOf(nowMillis));
    }

    public Optional<RiderLocation> getRiderLocation(UUID riderId) {
        Map<Object, Object> entries = redisTemplate.opsForHash().entries(META_PREFIX + riderId);
        if (entries == null || entries.isEmpty() || !entries.containsKey("lat") || !entries.containsKey("lng")) {
            return Optional.empty();
        }
        double lat = Double.parseDouble(entries.get("lat").toString());
        double lng = Double.parseDouble(entries.get("lng").toString());
        long ts = entries.containsKey("ts") ? Long.parseLong(entries.get("ts").toString()) : Instant.now().toEpochMilli();
        return Optional.of(new RiderLocation(lat, lng, Instant.ofEpochMilli(ts)));
    }

    public boolean isRiderOnline(UUID riderId) {
        Double score = redisTemplate.opsForZSet().score(HEARTBEATS_ZSET, riderId.toString());
        if (score == null) {
            return false;
        }
        long cutoff = Instant.now().minusSeconds(properties.getLocation().getOfflineThresholdSeconds()).toEpochMilli();
        return score.longValue() >= cutoff;
    }

    public List<NearbyRider> findNearbyOnlineRiders(double latitude, double longitude, double radiusKm, int limit) {
        RedisGeoCommands.GeoRadiusCommandArgs args = RedisGeoCommands.GeoRadiusCommandArgs
                .newGeoRadiusArgs()
                .includeDistance()
                .includeCoordinates()
                .sortAscending()
                .limit(limit);

        GeoResults<RedisGeoCommands.GeoLocation<String>> results = redisTemplate.opsForGeo()
                .radius(GEO_KEY, new Circle(new Point(longitude, latitude), new Distance(radiusKm, Metrics.KILOMETERS)), args);

        if (results == null || results.getContent().isEmpty()) {
            return List.of();
        }

        long cutoff = Instant.now().minusSeconds(properties.getLocation().getOfflineThresholdSeconds()).toEpochMilli();
        List<NearbyRider> nearby = new ArrayList<>();
        String[] members = results.getContent().stream()
                .map(result -> result.getContent().getName()).toArray(String[]::new);
        List<Double> scores = redisTemplate.opsForZSet().score(HEARTBEATS_ZSET, (Object[]) members);
        if (scores == null) return List.of();
        int index = 0;
        for (GeoResult<RedisGeoCommands.GeoLocation<String>> geoResult : results) {
            String member = geoResult.getContent().getName();
            Double hbScore = scores.get(index++);
            if (hbScore == null || hbScore.longValue() < cutoff) {
                continue;
            }
            Point point = geoResult.getContent().getPoint();
            double distKm = geoResult.getDistance() != null ? geoResult.getDistance().getValue() : 0.0;
            nearby.add(new NearbyRider(
                    UUID.fromString(member),
                    distKm,
                    point != null ? point.getY() : latitude,
                    point != null ? point.getX() : longitude
            ));
        }
        return nearby;
    }

    public List<UUID> evictStaleRiders() {
        long cutoff = Instant.now().minusSeconds(properties.getLocation().getOfflineThresholdSeconds()).toEpochMilli();
        Set<String> stale = redisTemplate.opsForZSet().rangeByScore(HEARTBEATS_ZSET, 0, cutoff);
        if (stale == null || stale.isEmpty()) {
            return List.of();
        }
        String[] members = stale.toArray(new String[0]);
        redisTemplate.opsForZSet().remove(HEARTBEATS_ZSET, (Object[]) members);
        redisTemplate.opsForGeo().remove(GEO_KEY, members);
        return stale.stream().map(UUID::fromString).toList();
    }

    public long countOnlineRiders() {
        long cutoff = Instant.now().minusSeconds(properties.getLocation().getOfflineThresholdSeconds()).toEpochMilli();
        Long count = redisTemplate.opsForZSet().count(HEARTBEATS_ZSET, cutoff, Double.POSITIVE_INFINITY);
        return count != null ? count : 0L;
    }

    private long storeRiderLocationInRedis(UUID riderId, double latitude, double longitude, long pingMillis, long heartbeatMillis) {
        Long result = redisTemplate.execute(STORE_PING, List.of(GEO_KEY, HEARTBEATS_ZSET, META_PREFIX + riderId),
                riderId.toString(), Double.toString(longitude), Double.toString(latitude),
                Long.toString(pingMillis), Long.toString(heartbeatMillis));
        if (result == null) throw new IllegalStateException("Missing Redis ping result");
        if (result < 0) throw new ConflictException("Stale location update rejected (older than latest recorded ping)");
        return result;
    }
}
