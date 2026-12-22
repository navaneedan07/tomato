package com.tomato.rider.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "riders")
public class Rider {

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false, unique = true)
    private UUID userId;

    @Column(nullable = false)
    private String name;

    @Column(nullable = false)
    private int capacity = 2;

    @Column(name = "active_order_count", nullable = false)
    private int activeOrderCount = 0;

    @Column(name = "reserved_offer_count", nullable = false)
    private int reservedOfferCount = 0;

    @Enumerated(EnumType.STRING)
    @Column(name = "availability_status", nullable = false, length = 32)
    private RiderAvailabilityStatus availabilityStatus = RiderAvailabilityStatus.OFFLINE;

    @Column(name = "last_location_at")
    private Instant lastLocationAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    public Rider() {}

    public Rider(UUID id, UUID userId, String name, int capacity, RiderAvailabilityStatus availabilityStatus, Instant createdAt) {
        this.id = id;
        this.userId = userId;
        this.name = name;
        this.capacity = capacity;
        this.activeOrderCount = 0;
        this.reservedOfferCount = 0;
        this.availabilityStatus = availabilityStatus;
        this.createdAt = createdAt;
    }

    public boolean hasAvailableCapacity() {
        return (activeOrderCount + reservedOfferCount) < capacity;
    }

    public int remainingCapacity() {
        return Math.max(0, capacity - activeOrderCount - reservedOfferCount);
    }

    public void refreshAvailabilityAfterCountChange() {
        if (availabilityStatus == RiderAvailabilityStatus.OFFLINE) {
            return;
        }
        if ((activeOrderCount + reservedOfferCount) >= capacity) {
            this.availabilityStatus = RiderAvailabilityStatus.BUSY;
        } else {
            this.availabilityStatus = RiderAvailabilityStatus.ONLINE;
        }
    }

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getUserId() { return userId; }
    public void setUserId(UUID userId) { this.userId = userId; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public int getCapacity() { return capacity; }
    public void setCapacity(int capacity) { this.capacity = capacity; }
    public int getActiveOrderCount() { return activeOrderCount; }
    public void setActiveOrderCount(int activeOrderCount) { this.activeOrderCount = activeOrderCount; }
    public int getReservedOfferCount() { return reservedOfferCount; }
    public void setReservedOfferCount(int reservedOfferCount) { this.reservedOfferCount = reservedOfferCount; }
    public RiderAvailabilityStatus getAvailabilityStatus() { return availabilityStatus; }
    public void setAvailabilityStatus(RiderAvailabilityStatus availabilityStatus) { this.availabilityStatus = availabilityStatus; }
    public Instant getLastLocationAt() { return lastLocationAt; }
    public void setLastLocationAt(Instant lastLocationAt) { this.lastLocationAt = lastLocationAt; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}
