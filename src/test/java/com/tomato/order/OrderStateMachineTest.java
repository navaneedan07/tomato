package com.tomato.order;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.tomato.auth.entity.UserRole;
import com.tomato.common.exception.ForbiddenException;
import com.tomato.common.exception.InvalidTransitionException;
import com.tomato.config.AppProperties;
import com.tomato.dispatch.repository.OrderAssignmentRepository;
import com.tomato.offer.repository.RiderOfferRepository;
import com.tomato.order.dto.OrderResponse;
import com.tomato.order.entity.Order;
import com.tomato.order.entity.OrderStatus;
import com.tomato.order.entity.OutboxEvent;
import com.tomato.order.entity.PaymentStatus;
import com.tomato.order.repository.OrderRepository;
import com.tomato.order.repository.OrderStatusHistoryRepository;
import com.tomato.order.repository.OutboxEventRepository;
import com.tomato.order.state.OrderStateMachine;
import com.tomato.rider.repository.RiderRepository;
import com.tomato.security.UserPrincipal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrderStateMachineTest {

    @Mock private OrderRepository orderRepository;
    @Mock private OrderStatusHistoryRepository historyRepository;
    @Mock private OutboxEventRepository outboxEventRepository;
    @Mock private OrderAssignmentRepository assignmentRepository;
    @Mock private RiderOfferRepository offerRepository;
    @Mock private RiderRepository riderRepository;

    private OrderStateMachine stateMachine;
    private UUID customerId;
    private UUID restaurantId;
    private UUID riderId;
    private UserPrincipal customer;
    private UserPrincipal restaurant;
    private UserPrincipal rider;
    private UserPrincipal admin;

    @BeforeEach
    void setUp() {
        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        stateMachine = new OrderStateMachine(orderRepository, historyRepository, outboxEventRepository,
                assignmentRepository, offerRepository, riderRepository, mapper, new AppProperties());
        customerId = UUID.randomUUID();
        restaurantId = UUID.randomUUID();
        riderId = UUID.randomUUID();
        customer = new UserPrincipal(UUID.randomUUID(), customerId, "c@t.com", UserRole.CUSTOMER);
        restaurant = new UserPrincipal(UUID.randomUUID(), restaurantId, "r@t.com", UserRole.RESTAURANT);
        rider = new UserPrincipal(UUID.randomUUID(), riderId, "d@t.com", UserRole.RIDER);
        admin = new UserPrincipal(UUID.randomUUID(), UUID.randomUUID(), "a@t.com", UserRole.ADMIN);
    }

    @Test
    void cannotAcceptOrderBeforePaymentSucceeds() {
        Order order = baseOrder(OrderStatus.PLACED, PaymentStatus.PENDING);
        when(orderRepository.findByIdForUpdate(order.getId())).thenReturn(Optional.of(order));

        assertThatThrownBy(() -> stateMachine.transition(order.getId(), OrderStatus.ACCEPTED, restaurant))
                .isInstanceOf(InvalidTransitionException.class)
                .hasMessageContaining("payment");
    }

    @Test
    void readyTransitionPublishesOrderReadyOutboxEvent() {
        Order order = baseOrder(OrderStatus.ACCEPTED, PaymentStatus.SUCCESS);
        when(orderRepository.findByIdForUpdate(order.getId())).thenReturn(Optional.of(order));
        when(orderRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        OrderResponse res = stateMachine.transition(order.getId(), OrderStatus.READY, restaurant);

        assertThat(res.status()).isEqualTo(OrderStatus.READY);
        assertThat(res.readyAt()).isNotNull();

        ArgumentCaptor<OutboxEvent> captor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxEventRepository, atLeastOnce()).save(captor.capture());
        List<String> eventTypes = captor.getAllValues().stream().map(OutboxEvent::getEventType).toList();
        assertThat(eventTypes).contains("ORDER_READY", "ORDER_STATUS_CHANGED");
    }

    @Test
    void rejectsIllegalSkipTransitionPlacedToReady() {
        Order order = baseOrder(OrderStatus.PLACED, PaymentStatus.SUCCESS);
        when(orderRepository.findByIdForUpdate(order.getId())).thenReturn(Optional.of(order));

        assertThatThrownBy(() -> stateMachine.transition(order.getId(), OrderStatus.READY, restaurant))
                .isInstanceOf(InvalidTransitionException.class);
    }

    @Test
    void customerCanCancelBeforePickupButNotAfterPickup() {
        Order readyOrder = baseOrder(OrderStatus.READY, PaymentStatus.SUCCESS);
        when(orderRepository.findByIdForUpdate(readyOrder.getId())).thenReturn(Optional.of(readyOrder));
        when(orderRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(assignmentRepository.findByOrderIdAndAssignmentStatus(any(), any())).thenReturn(Optional.empty());
        when(offerRepository.findByOrderIdAndOfferStatus(any(), any())).thenReturn(Optional.empty());

        OrderResponse cancelled = stateMachine.transition(readyOrder.getId(), OrderStatus.CANCELLED, customer);
        assertThat(cancelled.status()).isEqualTo(OrderStatus.CANCELLED);

        Order pickedUpOrder = baseOrder(OrderStatus.PICKED_UP, PaymentStatus.SUCCESS);
        when(orderRepository.findByIdForUpdate(pickedUpOrder.getId())).thenReturn(Optional.of(pickedUpOrder));

        assertThatThrownBy(() -> stateMachine.transition(pickedUpOrder.getId(), OrderStatus.CANCELLED, customer))
                .isInstanceOf(InvalidTransitionException.class)
                .hasMessageContaining("after pickup");
    }

    @Test
    void adminCanCancelAfterPickupAndOtherCustomerIsForbidden() {
        Order pickedUpOrder = baseOrder(OrderStatus.PICKED_UP, PaymentStatus.SUCCESS);
        when(orderRepository.findByIdForUpdate(pickedUpOrder.getId())).thenReturn(Optional.of(pickedUpOrder));
        when(orderRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(assignmentRepository.findByOrderIdAndAssignmentStatus(any(), any())).thenReturn(Optional.empty());
        when(offerRepository.findByOrderIdAndOfferStatus(any(), any())).thenReturn(Optional.empty());

        OrderResponse res = stateMachine.transition(pickedUpOrder.getId(), OrderStatus.CANCELLED, admin);
        assertThat(res.status()).isEqualTo(OrderStatus.CANCELLED);

        Order placedOrder = baseOrder(OrderStatus.PLACED, PaymentStatus.PENDING);
        when(orderRepository.findByIdForUpdate(placedOrder.getId())).thenReturn(Optional.of(placedOrder));
        UserPrincipal otherCustomer = new UserPrincipal(UUID.randomUUID(), UUID.randomUUID(), "x@t.com", UserRole.CUSTOMER);

        assertThatThrownBy(() -> stateMachine.transition(placedOrder.getId(), OrderStatus.CANCELLED, otherCustomer))
                .isInstanceOf(ForbiddenException.class);
    }

    private Order baseOrder(OrderStatus status, PaymentStatus paymentStatus) {
        Order o = new Order();
        o.setId(UUID.randomUUID());
        o.setCustomerId(customerId);
        o.setRestaurantId(restaurantId);
        o.setStatus(status);
        o.setPaymentStatus(paymentStatus);
        o.setTotal(new BigDecimal("250.00"));
        o.setPickupLatitude(13.0827);
        o.setPickupLongitude(80.2707);
        o.setDeliveryLatitude(13.0900);
        o.setDeliveryLongitude(80.2800);
        o.setCreatedAt(Instant.now());
        o.setUpdatedAt(Instant.now());
        return o;
    }
}
