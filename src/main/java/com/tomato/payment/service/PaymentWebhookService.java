package com.tomato.payment.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomato.common.exception.BadRequestException;
import com.tomato.common.exception.ConflictException;
import com.tomato.common.exception.ResourceNotFoundException;
import com.tomato.common.exception.UnauthorizedException;
import com.tomato.config.AppProperties;
import com.tomato.order.entity.Order;
import com.tomato.order.entity.PaymentStatus;
import com.tomato.order.repository.OrderRepository;
import com.tomato.payment.dto.PaymentWebhookPayload;
import com.tomato.payment.entity.PaymentEvent;
import com.tomato.payment.repository.PaymentEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;

@Service
public class PaymentWebhookService {

    private static final Logger log = LoggerFactory.getLogger(PaymentWebhookService.class);

    private final AppProperties properties;
    private final ObjectMapper objectMapper;
    private final OrderRepository orderRepository;
    private final PaymentEventRepository paymentEventRepository;

    public PaymentWebhookService(AppProperties properties,
                                 ObjectMapper objectMapper,
                                 OrderRepository orderRepository,
                                 PaymentEventRepository paymentEventRepository) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.orderRepository = orderRepository;
        this.paymentEventRepository = paymentEventRepository;
    }

    @Transactional
    public Map<String, Object> processWebhook(byte[] rawBody, String signatureHeader) {
        verifySignature(rawBody, signatureHeader);

        PaymentWebhookPayload payload = parsePayload(rawBody);
        if (payload.id() == null || payload.id().isBlank()
                || payload.type() == null || payload.type().isBlank()
                || payload.data() == null || payload.data().order_id() == null || payload.data().amount() == null) {
            throw new BadRequestException("Incomplete payment webhook payload");
        }

        if (paymentEventRepository.existsByProviderEventId(payload.id())) {
            throw new ConflictException("Duplicate or replayed payment event: " + payload.id());
        }

        Order order = orderRepository.findByIdForUpdate(payload.data().order_id())
                .orElseThrow(() -> new ResourceNotFoundException("Order not found: " + payload.data().order_id()));

        if (order.getTotal().compareTo(payload.data().amount()) != 0) {
            throw new BadRequestException("Payment amount does not match order total");
        }

        if (order.getPaymentStatus() == PaymentStatus.SUCCESS) {
            throw new ConflictException("Order payment has already been processed");
        }

        Instant now = Instant.now();
        try {
            paymentEventRepository.saveAndFlush(new PaymentEvent(
                    UUID.randomUUID(),
                    payload.id(),
                    order.getId(),
                    payload.type(),
                    payload.data().amount(),
                    "PROCESSED",
                    now
            ));
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException("Duplicate or replayed payment event: " + payload.id());
        }

        if ("payment.succeeded".equals(payload.type())) {
            order.setPaymentStatus(PaymentStatus.SUCCESS);
            order.setUpdatedAt(now);
            orderRepository.save(order);
        } else if ("payment.failed".equals(payload.type())) {
            order.setPaymentStatus(PaymentStatus.FAILED);
            order.setUpdatedAt(now);
            orderRepository.save(order);
        } else {
            throw new BadRequestException("Unsupported payment event type: " + payload.type());
        }

        log.info("Processed payment event id={} type={} orderId={}", payload.id(), payload.type(), order.getId());
        return Map.of(
                "status", "processed",
                "event_id", payload.id(),
                "order_id", order.getId().toString(),
                "payment_status", order.getPaymentStatus().name()
        );
    }

    public void verifySignature(byte[] rawBody, String signatureHeader) {
        if (signatureHeader == null || signatureHeader.isBlank()) {
            throw new UnauthorizedException("Missing X-Signature header");
        }

        String timestampStr = null;
        String providedSig = null;
        for (String part : signatureHeader.split(",")) {
            String[] kv = part.trim().split("=", 2);
            if (kv.length != 2) {
                continue;
            }
            if ("t".equals(kv[0].trim())) {
                timestampStr = kv[1].trim();
            } else if ("v1".equals(kv[0].trim())) {
                providedSig = kv[1].trim().toLowerCase();
            }
        }

        if (timestampStr == null || providedSig == null || providedSig.isEmpty()) {
            throw new UnauthorizedException("Malformed X-Signature header");
        }

        long timestampSeconds;
        try {
            timestampSeconds = Long.parseLong(timestampStr);
        } catch (NumberFormatException ex) {
            throw new UnauthorizedException("Invalid timestamp in X-Signature header");
        }

        long nowSeconds = Instant.now().getEpochSecond();
        long tolerance = properties.getPayment().getTimestampToleranceSeconds();
        if (Math.abs(nowSeconds - timestampSeconds) > tolerance) {
            throw new UnauthorizedException("Payment webhook signature timestamp is outside allowed tolerance");
        }

        String expectedSig = computeHmacSha256Hex(
                properties.getPayment().getWebhookSecret(),
                timestampStr + "." + new String(rawBody, StandardCharsets.UTF_8)
        );

        byte[] expectedBytes = expectedSig.getBytes(StandardCharsets.UTF_8);
        byte[] providedBytes = providedSig.getBytes(StandardCharsets.UTF_8);
        if (!MessageDigest.isEqual(expectedBytes, providedBytes)) {
            throw new UnauthorizedException("Invalid payment webhook signature");
        }
    }

    public static String computeHmacSha256Hex(String secret, String message) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] hmac = mac.doFinal(message.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hmac);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to compute HMAC-SHA256", e);
        }
    }

    private PaymentWebhookPayload parsePayload(byte[] rawBody) {
        try {
            return objectMapper.readValue(rawBody, PaymentWebhookPayload.class);
        } catch (Exception ex) {
            throw new BadRequestException("Invalid JSON in payment webhook payload");
        }
    }
}
