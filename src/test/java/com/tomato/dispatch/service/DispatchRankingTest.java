package com.tomato.dispatch.service;

import com.tomato.config.AppProperties;
import com.tomato.location.dto.NearbyRider;
import com.tomato.order.entity.Order;
import com.tomato.order.repository.OrderRepository;
import com.tomato.rider.repository.RiderRepository;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class DispatchRankingTest {
    @Test
    void ranksHundredRidersWithOneRouteReadAfterSupplyLookup() {
        RiderRepository riders = mock(RiderRepository.class);
        OrderRepository orders = mock(OrderRepository.class);
        var engine = new DispatchEngineService(orders, riders, null, null, null,
                new AppProperties(), mock(PlatformTransactionManager.class), null, null);
        var nearby = IntStream.range(0, 100)
                .mapToObj(i -> new NearbyRider(UUID.randomUUID(), 1 + i * 0.01, 13, 80))
                .toList();
        var available = nearby.subList(2, 100).stream().map(NearbyRider::riderId).toList();
        Order matching = new Order();
        matching.setAssignedRiderId(nearby.get(5).riderId());
        matching.setPickupLatitude(13);
        matching.setPickupLongitude(80.01);
        matching.setDeliveryLatitude(13);
        matching.setDeliveryLongitude(80.02);
        when(orders.findByAssignedRiderIdInAndStatusIn(any(), any())).thenReturn(List.of(matching));

        var ranked = engine.rankCandidates(nearby, Set.of(nearby.getFirst().riderId()), matching, Set.copyOf(available));
        assertThat(ranked).extracting(DispatchEngineService.Candidate::rider)
                .hasSize(98).startsWith(nearby.get(5), nearby.get(2));
        assertThat(ranked.getFirst().route().savedKm()).isPositive();
        verify(orders).findByAssignedRiderIdInAndStatusIn(any(), any());
        verifyNoMoreInteractions(riders, orders);
    }

    @Test
    void surgeUsesFreeSlotsAndRouteRejectsExcessiveDetours() {
        assertThat(DispatchEngineService.isSurge(3, 2)).isTrue();
        assertThat(DispatchEngineService.isSurge(3, 3)).isFalse();
        assertThat(DispatchEngineService.isSurge(1, 0)).isTrue();
        Order far = new Order();
        far.setDeliveryLatitude(12);
        assertThat(BatchRoute.best(new NearbyRider(UUID.randomUUID(),0,0,0), new Order(), far,2,25)).isNull();
    }
}
