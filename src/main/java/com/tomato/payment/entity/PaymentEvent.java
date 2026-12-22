package com.tomato.payment.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "payment_events")
public class PaymentEvent {

    @Id
    private UUID id;

    @Column(name = "provider_event_id", nullable = false, unique = true)
    private String providerEventId;

    @Column(name = "order_id", nullable = false)
    private UUID orderId;

    @Column(name = "event_type", nullable = false, length = 64)
    private String eventType;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal amount;

    @Column(name = "processing_status", nullable = false, length = 32)
    private String processingStatus;

    @Column(name = "received_at", nullable = false)
    private Instant receivedAt;

    public PaymentEvent() {}

    public PaymentEvent(UUID id, String providerEventId, UUID orderId, String eventType, BigDecimal amount,
                        String processingStatus, Instant receivedAt) {
        this.id = id;
        this.providerEventId = providerEventId;
        this.orderId = orderId;
        this.eventType = eventType;
        this.amount = amount;
        this.processingStatus = processingStatus;
        this.receivedAt = receivedAt;
    }

    public UUID getId() { return id; }
    public String getProviderEventId() { return providerEventId; }
    public UUID getOrderId() { return orderId; }
    public String getEventType() { return eventType; }
    public BigDecimal getAmount() { return amount; }
    public String getProcessingStatus() { return processingStatus; }
    public Instant getReceivedAt() { return receivedAt; }
}
