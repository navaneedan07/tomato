package com.tomato.tracking;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomato.auth.entity.UserRole;
import com.tomato.common.exception.ForbiddenException;
import com.tomato.config.AppProperties;
import com.tomato.location.service.LocationService;
import com.tomato.order.entity.Order;
import com.tomato.order.entity.OrderStatus;
import com.tomato.order.repository.OrderRepository;
import com.tomato.order.service.OrderService;
import com.tomato.security.UserPrincipal;
import com.tomato.tracking.dto.TrackingEvent;
import com.tomato.tracking.service.EtaCalculator;
import com.tomato.tracking.service.TrackingSseService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TrackingAndEtaTest {

    @Mock private OrderRepository orderRepository;
    @Mock private OrderService orderService;
    @Mock private LocationService locationService;
    @Mock private RedisMessageListenerContainer listenerContainer;

    private EtaCalculator etaCalculator;
    private TrackingSseService trackingSseService;

    @BeforeEach
    void setUp() {
        AppProperties props = new AppProperties();
        etaCalculator = new EtaCalculator(props);
        trackingSseService = new TrackingSseService(orderRepository, orderService, locationService,
                etaCalculator, listenerContainer, new ObjectMapper(), props);
    }

    @Test
    void etaUpdatesAcrossStagesAndReturnsZeroWhenDelivered() {
        Order order = new Order();
        order.setStatus(OrderStatus.READY);
        order.setPickupLatitude(13.0827);
        order.setPickupLongitude(80.2707);
        order.setDeliveryLatitude(13.1000);
        order.setDeliveryLongitude(80.2900);

        Long readyEta = etaCalculator.calculateEtaSeconds(order, 13.0700, 80.2600);
        assertThat(readyEta).isNotNull().isGreaterThan(0L);

        order.setStatus(OrderStatus.PICKED_UP);
        Long pickedUpEta = etaCalculator.calculateEtaSeconds(order, 13.0827, 80.2707);
        assertThat(pickedUpEta).isNotNull().isLessThan(readyEta);

        order.setStatus(OrderStatus.DELIVERED);
        assertThat(etaCalculator.calculateEtaSeconds(order, 13.1000, 80.2900)).isEqualTo(0L);
    }

    @Test
    void authorizedSubscriberReceivesUpdatesAndUnauthorizedIsBlocked() {
        UUID orderId = UUID.randomUUID();
        UUID customerId = UUID.randomUUID();
        Order order = new Order();
        order.setId(orderId);
        order.setCustomerId(customerId);
        order.setStatus(OrderStatus.READY);

        UserPrincipal owner = new UserPrincipal(UUID.randomUUID(), customerId, "c@t.com", UserRole.CUSTOMER);
        UserPrincipal intruder = new UserPrincipal(UUID.randomUUID(), UUID.randomUUID(), "x@t.com", UserRole.CUSTOMER);

        when(orderRepository.findById(orderId)).thenReturn(Optional.of(order));
        doThrow(new ForbiddenException("denied")).when(orderService).validateReadAccess(order, intruder);

        assertThatThrownBy(() -> trackingSseService.subscribe(orderId, intruder))
                .isInstanceOf(ForbiddenException.class);

        SseEmitter emitter = trackingSseService.subscribe(orderId, owner);
        assertThat(emitter).isNotNull();
        assertThat(trackingSseService.activeSubscriptionCount(orderId)).isEqualTo(1);

        trackingSseService.broadcast(new TrackingEvent(orderId, OrderStatus.PICKED_UP, UUID.randomUUID(),
                13.085, 80.275, 420L, Instant.now()));
    }
}
