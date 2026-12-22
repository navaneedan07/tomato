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
    void ranksHundredRidersWithTwoReadsAndConsidersEveryActiveRoute() {
        RiderRepository riders = mock(RiderRepository.class);
        OrderRepository orders = mock(OrderRepository.class);
        var engine = new DispatchEngineService(orders, riders, null, null, null,
                new AppProperties(), mock(PlatformTransactionManager.class));
        var nearby = IntStream.range(0, 100)
                .mapToObj(i -> new NearbyRider(UUID.randomUUID(), 1 + i * 0.01, 13, 80))
                .toList();
        var available = nearby.subList(2, 100).stream().map(NearbyRider::riderId).toList();
        when(riders.findAvailableIds(nearby.subList(1, 100).stream().map(NearbyRider::riderId).toList()))
                .thenReturn(available);
        Order far = mock(Order.class);
        when(far.getPickupLatitude()).thenReturn(45.0);
        Order matching = mock(Order.class);
        when(matching.getAssignedRiderId()).thenReturn(nearby.get(5).riderId());
        when(orders.findByAssignedRiderIdInAndStatusIn(any(), any())).thenReturn(List.of(far, matching));

        var ranked = engine.rankCandidates(nearby, Set.of(nearby.getFirst().riderId()), mock(Order.class));

        assertThat(ranked).hasSize(98).startsWith(nearby.get(5), nearby.get(2));
        verify(riders).findAvailableIds(any());
        verify(orders).findByAssignedRiderIdInAndStatusIn(any(), any());
        verifyNoMoreInteractions(riders, orders);
    }
}
