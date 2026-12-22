package com.tomato.location;

import com.tomato.auth.entity.UserRole;
import com.tomato.common.exception.ConflictException;
import com.tomato.common.exception.ForbiddenException;
import com.tomato.config.AppProperties;
import com.tomato.location.dto.LocationUpdateRequest;
import com.tomato.location.service.LocationService;
import com.tomato.order.repository.OrderRepository;
import com.tomato.rider.repository.RiderRepository;
import com.tomato.security.UserPrincipal;
import com.tomato.tracking.service.EtaCalculator;
import com.tomato.tracking.service.TrackingEventPublisher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.GeoOperations;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LocationServiceTest {

    @Mock private StringRedisTemplate redisTemplate;
    @Mock private HashOperations<String, Object, Object> hashOps;
    @Mock private GeoOperations<String, String> geoOps;
    @Mock private ZSetOperations<String, String> zSetOps;
    @Mock private RiderRepository riderRepository;
    @Mock private OrderRepository orderRepository;
    @Mock private TrackingEventPublisher trackingEventPublisher;

    private LocationService locationService;

    private void stubPing(long result) {
        when(redisTemplate.execute(org.mockito.ArgumentMatchers.<org.springframework.data.redis.core.script.RedisScript<Long>>any(),
                org.mockito.ArgumentMatchers.anyList(), any(Object[].class))).thenReturn(result);
    }

    @BeforeEach
    void setUp() {
        AppProperties props = new AppProperties();
        locationService = new LocationService(redisTemplate, riderRepository, orderRepository,
                new EtaCalculator(props), trackingEventPublisher, props);
    }

    @Test
    void rejectsStalePingOlderThanLastTimestamp() {
        UUID riderId = UUID.randomUUID();
        UserPrincipal rider = new UserPrincipal(UUID.randomUUID(), riderId, "r@t.com", UserRole.RIDER);
        Instant now = Instant.now();

        when(riderRepository.existsById(riderId)).thenReturn(true);
        stubPing(-1L);

        LocationUpdateRequest staleReq = new LocationUpdateRequest(13.08, 80.27, now.minusSeconds(10));

        assertThatThrownBy(() -> locationService.ingestLocation(riderId, staleReq, rider))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("Stale");
    }

    @Test
    void validPingUpdatesRedisGeoAndHeartbeats() {
        UUID riderId = UUID.randomUUID();
        UserPrincipal rider = new UserPrincipal(UUID.randomUUID(), riderId, "r@t.com", UserRole.RIDER);
        Instant now = Instant.now();

        when(riderRepository.existsById(riderId)).thenReturn(true);
        when(redisTemplate.opsForHash()).thenReturn(hashOps);
        stubPing(0L);
        when(orderRepository.findByAssignedRiderIdAndStatusIn(eq(riderId), any())).thenReturn(List.of());

        Map<String, Object> result = locationService.ingestLocation(
                riderId, new LocationUpdateRequest(13.0827, 80.2707, now), rider);

        assertThat(result.get("status")).isEqualTo("updated");
        verify(redisTemplate).execute(org.mockito.ArgumentMatchers.<org.springframework.data.redis.core.script.RedisScript<Long>>any(),
                eq(List.of(LocationService.GEO_KEY, LocationService.HEARTBEATS_ZSET, "rider:meta:" + riderId)),
                eq(riderId.toString()), eq("80.2707"), eq("13.0827"), eq(Long.toString(now.toEpochMilli())), anyString());
        verify(riderRepository).touchLocationAndMarkOnline(eq(riderId), eq(now));
    }

    @Test
    void unauthorizedRiderCannotUpdateAnotherRidersLocation() {
        UUID rider1 = UUID.randomUUID();
        UUID rider2 = UUID.randomUUID();
        UserPrincipal p1 = new UserPrincipal(UUID.randomUUID(), rider1, "r1@t.com", UserRole.RIDER);

        assertThatThrownBy(() -> locationService.ingestLocation(
                rider2, new LocationUpdateRequest(13.08, 80.27, Instant.now()), p1))
                .isInstanceOf(ForbiddenException.class);
    }

    @Test
    void evictStaleRidersRemovesSilentRidersFromRedis() {
        UUID staleRider = UUID.randomUUID();
        when(redisTemplate.opsForZSet()).thenReturn(zSetOps);
        when(redisTemplate.opsForGeo()).thenReturn(geoOps);
        when(zSetOps.rangeByScore(eq(LocationService.HEARTBEATS_ZSET), eq(0.0), anyDouble()))
                .thenReturn(Set.of(staleRider.toString()));

        List<UUID> evicted = locationService.evictStaleRiders();

        assertThat(evicted).containsExactly(staleRider);
        verify(geoOps).remove(LocationService.GEO_KEY, staleRider.toString());
    }
}
