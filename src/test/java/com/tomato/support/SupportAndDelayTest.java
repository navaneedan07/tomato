package com.tomato.support;

import com.tomato.auth.entity.UserRole;
import com.tomato.common.exception.ForbiddenException;
import com.tomato.location.dto.RiderLocation;
import com.tomato.location.service.LocationService;
import com.tomato.offer.entity.OfferStatus;
import com.tomato.offer.entity.RiderOffer;
import com.tomato.offer.repository.RiderOfferRepository;
import com.tomato.operations.dto.DelayCategory;
import com.tomato.operations.dto.DelayClassificationResult;
import com.tomato.operations.service.DelayClassificationService;
import com.tomato.order.entity.Order;
import com.tomato.order.entity.OrderStatus;
import com.tomato.order.entity.PaymentStatus;
import com.tomato.order.repository.OrderRepository;
import com.tomato.order.repository.OrderStatusHistoryRepository;
import com.tomato.security.UserPrincipal;
import com.tomato.support.dto.SupportAskRequest;
import com.tomato.support.dto.SupportAskResponse;
import com.tomato.support.service.LlmClient;
import com.tomato.support.service.SupportService;
import com.tomato.support.service.SupportToolsService;
import com.tomato.tracking.service.EtaCalculator;
import com.tomato.config.AppProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SupportAndDelayTest {

    @Mock private OrderRepository orderRepository;
    @Mock private OrderStatusHistoryRepository historyRepository;
    @Mock private RiderOfferRepository offerRepository;
    @Mock private LocationService locationService;
    @Mock private LlmClient llmClient;

    private DelayClassificationService delayService;
    private SupportService supportService;

    @BeforeEach
    void setUp() {
        delayService = new DelayClassificationService(orderRepository, historyRepository, offerRepository);
        SupportToolsService toolsService = new SupportToolsService(orderRepository, historyRepository,
                locationService, new EtaCalculator(new AppProperties()), delayService);
        supportService = new SupportService(orderRepository, toolsService, llmClient, new io.micrometer.core.instrument.simple.SimpleMeterRegistry());
    }

    @Test
    void groundedFallbackAnswersFromDatabaseWhenLlmUnavailable() {
        UUID customerId = UUID.randomUUID();
        UUID riderId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();

        Order order = new Order();
        order.setId(orderId);
        order.setCustomerId(customerId);
        order.setStatus(OrderStatus.PICKED_UP);
        order.setPaymentStatus(PaymentStatus.SUCCESS);
        order.setTotal(new BigDecimal("300.00"));
        order.setAssignedRiderId(riderId);
        order.setPickupLatitude(13.0827);
        order.setPickupLongitude(80.2707);
        order.setDeliveryLatitude(13.0950);
        order.setDeliveryLongitude(80.2850);
        order.setCreatedAt(Instant.now().minusSeconds(600));
        order.setUpdatedAt(Instant.now().minusSeconds(120));

        when(orderRepository.findById(orderId)).thenReturn(Optional.of(order));
        when(orderRepository.existsById(orderId)).thenReturn(true);
        when(historyRepository.findByOrderIdOrderByCreatedAtAsc(orderId)).thenReturn(List.of());
        when(offerRepository.findByOrderIdOrderByCreatedAtAsc(orderId)).thenReturn(List.of());
        when(locationService.getRiderLocation(riderId)).thenReturn(Optional.of(new RiderLocation(13.0890, 80.2780, Instant.now())));
        when(llmClient.isConfigured()).thenReturn(false);

        UserPrincipal customer = new UserPrincipal(UUID.randomUUID(), customerId, "c@t.com", UserRole.CUSTOMER);
        SupportAskResponse response = supportService.ask(new SupportAskRequest(orderId, "Where is my order?"), customer);

        assertThat(response.grounded()).isTrue();
        assertThat(response.source()).isEqualTo("deterministic_fallback");
        assertThat(response.answer()).contains("PICKED_UP").contains("13.089");
        assertThat(response.toolsCalled()).contains("getOrderStatus", "getRiderLocation", "getOrderETA");
    }

    @Test
    void missingOrderIsReportedHonestlyAndUnauthorizedOrderIsForbidden() {
        UUID missingId = UUID.randomUUID();
        when(orderRepository.findById(missingId)).thenReturn(Optional.empty());
        UserPrincipal customer = new UserPrincipal(UUID.randomUUID(), UUID.randomUUID(), "c@t.com", UserRole.CUSTOMER);

        SupportAskResponse missing = supportService.ask(new SupportAskRequest(missingId, "Where is it?"), customer);
        assertThat(missing.answer()).containsIgnoringCase("could not find");

        UUID otherOrderId = UUID.randomUUID();
        Order otherOrder = new Order();
        otherOrder.setId(otherOrderId);
        otherOrder.setCustomerId(UUID.randomUUID());
        when(orderRepository.findById(otherOrderId)).thenReturn(Optional.of(otherOrder));

        assertThatThrownBy(() -> supportService.ask(new SupportAskRequest(otherOrderId, "Where is it?"), customer))
                .isInstanceOf(ForbiddenException.class);
    }

    @Test
    void classifiesDispatchDelayWhenOffersExpired() {
        UUID orderId = UUID.randomUUID();
        Order order = new Order();
        order.setId(orderId);
        order.setStatus(OrderStatus.READY);
        order.setPaymentStatus(PaymentStatus.SUCCESS);
        order.setCreatedAt(Instant.now().minusSeconds(500));
        order.setReadyAt(Instant.now().minusSeconds(180));
        order.setUpdatedAt(Instant.now().minusSeconds(180));

        RiderOffer expired = new RiderOffer(UUID.randomUUID(), orderId, UUID.randomUUID(),
                OfferStatus.EXPIRED, Instant.now().minusSeconds(60), Instant.now().minusSeconds(90));

        when(orderRepository.findById(orderId)).thenReturn(Optional.of(order));
        when(historyRepository.findByOrderIdOrderByCreatedAtAsc(orderId)).thenReturn(List.of());
        when(offerRepository.findByOrderIdOrderByCreatedAtAsc(orderId)).thenReturn(List.of(expired));

        DelayClassificationResult result = delayService.classifyDelay(orderId);
        assertThat(result.category()).isEqualTo(DelayCategory.DISPATCH_DELAY);
    }
}
