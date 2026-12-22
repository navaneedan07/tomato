package com.tomato.offer;

import com.tomato.auth.entity.UserRole;
import com.tomato.common.exception.ConflictException;
import com.tomato.common.exception.ForbiddenException;
import com.tomato.config.AppProperties;
import com.tomato.dispatch.repository.OrderAssignmentRepository;
import com.tomato.dispatch.service.DispatchPublisher;
import com.tomato.location.service.LocationService;
import com.tomato.offer.entity.OfferStatus;
import com.tomato.offer.entity.RiderOffer;
import com.tomato.offer.repository.RiderOfferRepository;
import com.tomato.offer.service.OfferService;
import com.tomato.order.entity.Order;
import com.tomato.order.entity.OrderStatus;
import com.tomato.order.repository.OrderRepository;
import com.tomato.rider.entity.Rider;
import com.tomato.rider.entity.RiderAvailabilityStatus;
import com.tomato.rider.repository.RiderRepository;
import com.tomato.security.UserPrincipal;
import com.tomato.tracking.service.EtaCalculator;
import com.tomato.tracking.service.TrackingEventPublisher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OfferServiceTest {

    @Mock private RiderOfferRepository offerRepository;
    @Mock private OrderRepository orderRepository;
    @Mock private RiderRepository riderRepository;
    @Mock private OrderAssignmentRepository assignmentRepository;
    @Mock private DispatchPublisher dispatchPublisher;
    @Mock private LocationService locationService;
    @Mock private TrackingEventPublisher trackingEventPublisher;

    private OfferService offerService;

    @BeforeEach
    void setUp() {
        AppProperties props = new AppProperties();
        offerService = new OfferService(offerRepository, orderRepository, riderRepository,
                assignmentRepository, dispatchPublisher, locationService, new EtaCalculator(props),
                trackingEventPublisher, props);
    }

    @Test
    void acceptingExpiredOfferReturnsConflictAndDoesNotAssign() {
        UUID riderId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID offerId = UUID.randomUUID();

        RiderOffer expiredOffer = new RiderOffer(offerId, orderId, riderId, OfferStatus.PENDING,
                Instant.now().minusSeconds(5), Instant.now().minusSeconds(35));
        Order order = new Order();
        order.setId(orderId);
        order.setStatus(OrderStatus.READY);

        Rider rider = new Rider(riderId, UUID.randomUUID(), "R1", 2, RiderAvailabilityStatus.ONLINE, Instant.now());
        rider.setReservedOfferCount(1);

        var keys = org.mockito.Mockito.mock(RiderOfferRepository.OfferKeys.class);
        when(keys.getOrderId()).thenReturn(orderId);
        when(keys.getRiderId()).thenReturn(riderId);
        when(offerRepository.findKeys(offerId)).thenReturn(Optional.of(keys));
        when(orderRepository.findByIdForUpdate(orderId)).thenReturn(Optional.of(order));
        when(riderRepository.findByIdForUpdate(riderId)).thenReturn(Optional.of(rider));
        when(offerRepository.findByIdForUpdate(offerId)).thenReturn(Optional.of(expiredOffer));

        UserPrincipal riderPrincipal = new UserPrincipal(UUID.randomUUID(), riderId, "r@t.com", UserRole.RIDER);

        assertThatThrownBy(() -> offerService.acceptOffer(riderId, offerId, riderPrincipal))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("expired");

        assertThat(order.getAssignedRiderId()).isNull();
        verify(assignmentRepository, never()).saveAndFlush(any());
    }

    @Test
    void riderCannotAcceptAnotherRidersOffer() {
        UUID rider1 = UUID.randomUUID();
        UUID rider2 = UUID.randomUUID();
        UUID offerId = UUID.randomUUID();
        UserPrincipal p1 = new UserPrincipal(UUID.randomUUID(), rider1, "r1@t.com", UserRole.RIDER);

        assertThatThrownBy(() -> offerService.acceptOffer(rider2, offerId, p1))
                .isInstanceOf(ForbiddenException.class);
    }
}
