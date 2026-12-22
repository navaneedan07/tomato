package com.tomato.payment;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomato.common.exception.BadRequestException;
import com.tomato.common.exception.ConflictException;
import com.tomato.common.exception.ResourceNotFoundException;
import com.tomato.common.exception.UnauthorizedException;
import com.tomato.config.AppProperties;
import com.tomato.order.entity.Order;
import com.tomato.order.entity.OrderStatus;
import com.tomato.order.entity.PaymentStatus;
import com.tomato.order.repository.OrderRepository;
import com.tomato.payment.repository.PaymentEventRepository;
import com.tomato.payment.service.PaymentWebhookService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PaymentWebhookServiceTest {

    private static final String SECRET = UUID.randomUUID().toString();

    @Mock private OrderRepository orderRepository;
    @Mock private PaymentEventRepository paymentEventRepository;

    private PaymentWebhookService service;

    @BeforeEach
    void setUp() {
        AppProperties props = new AppProperties();
        props.getPayment().setWebhookSecret(SECRET);
        props.getPayment().setTimestampToleranceSeconds(300);
        service = new PaymentWebhookService(props, new ObjectMapper(), orderRepository, paymentEventRepository);
    }

    @Test
    void validSignedWebhookUpdatesOrderPaymentStatus() {
        UUID orderId = UUID.randomUUID();
        Order order = sampleOrder(orderId, new BigDecimal("250.00"));
        when(paymentEventRepository.existsByProviderEventId("evt_1")).thenReturn(false);
        when(orderRepository.findByIdForUpdate(orderId)).thenReturn(Optional.of(order));

        String raw = "{\"id\":\"evt_1\",\"type\":\"payment.succeeded\",\"data\":{\"order_id\":\"" + orderId + "\",\"amount\":250.00}}";
        String sig = sign(raw, Instant.now().getEpochSecond());

        Map<String, Object> result = service.processWebhook(raw.getBytes(StandardCharsets.UTF_8), sig);

        assertThat(result.get("payment_status")).isEqualTo("SUCCESS");
        assertThat(order.getPaymentStatus()).isEqualTo(PaymentStatus.SUCCESS);
    }

    @Test
    void forgedSignatureIsRejected() {
        String raw = "{\"id\":\"evt_2\",\"type\":\"payment.succeeded\",\"data\":{\"order_id\":\"" + UUID.randomUUID() + "\",\"amount\":250.00}}";
        String badSig = "t=" + Instant.now().getEpochSecond() + ",v1=deadbeef0000";

        assertThatThrownBy(() -> service.processWebhook(raw.getBytes(StandardCharsets.UTF_8), badSig))
                .isInstanceOf(UnauthorizedException.class);
    }

    @Test
    void staleTimestampIsRejected() {
        String raw = "{\"id\":\"evt_3\",\"type\":\"payment.succeeded\",\"data\":{\"order_id\":\"" + UUID.randomUUID() + "\",\"amount\":250.00}}";
        long oldTs = Instant.now().minusSeconds(600).getEpochSecond();
        String sig = sign(raw, oldTs);

        assertThatThrownBy(() -> service.processWebhook(raw.getBytes(StandardCharsets.UTF_8), sig))
                .isInstanceOf(UnauthorizedException.class)
                .hasMessageContaining("tolerance");
    }

    @Test
    void replayedEventIdIsRejectedWithConflict() {
        UUID orderId = UUID.randomUUID();
        when(paymentEventRepository.existsByProviderEventId("evt_dup")).thenReturn(true);

        String raw = "{\"id\":\"evt_dup\",\"type\":\"payment.succeeded\",\"data\":{\"order_id\":\"" + orderId + "\",\"amount\":250.00}}";
        String sig = sign(raw, Instant.now().getEpochSecond());

        assertThatThrownBy(() -> service.processWebhook(raw.getBytes(StandardCharsets.UTF_8), sig))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void incorrectAmountAndUnknownOrderAreRejected() {
        UUID orderId = UUID.randomUUID();
        Order order = sampleOrder(orderId, new BigDecimal("250.00"));
        when(paymentEventRepository.existsByProviderEventId(any())).thenReturn(false);
        when(orderRepository.findByIdForUpdate(orderId)).thenReturn(Optional.of(order));

        String wrongAmt = "{\"id\":\"evt_amt\",\"type\":\"payment.succeeded\",\"data\":{\"order_id\":\"" + orderId + "\",\"amount\":100.00}}";
        assertThatThrownBy(() -> service.processWebhook(wrongAmt.getBytes(StandardCharsets.UTF_8), sign(wrongAmt, Instant.now().getEpochSecond())))
                .isInstanceOf(BadRequestException.class);

        UUID unknownId = UUID.randomUUID();
        when(orderRepository.findByIdForUpdate(unknownId)).thenReturn(Optional.empty());
        String unknownBody = "{\"id\":\"evt_unk\",\"type\":\"payment.succeeded\",\"data\":{\"order_id\":\"" + unknownId + "\",\"amount\":250.00}}";
        assertThatThrownBy(() -> service.processWebhook(unknownBody.getBytes(StandardCharsets.UTF_8), sign(unknownBody, Instant.now().getEpochSecond())))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    private String sign(String rawBody, long ts) {
        String sig = PaymentWebhookService.computeHmacSha256Hex(SECRET, ts + "." + rawBody);
        return "t=" + ts + ",v1=" + sig;
    }

    private Order sampleOrder(UUID id, BigDecimal total) {
        Order o = new Order();
        o.setId(id);
        o.setStatus(OrderStatus.PLACED);
        o.setPaymentStatus(PaymentStatus.PENDING);
        o.setTotal(total);
        o.setCreatedAt(Instant.now());
        o.setUpdatedAt(Instant.now());
        return o;
    }
}
