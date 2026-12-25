package com.tomato.rider.repository;

import com.tomato.rider.entity.Rider;
import com.tomato.rider.entity.RiderAvailabilityStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RiderRepository extends JpaRepository<Rider, UUID> {

    Optional<Rider> findByUserId(UUID userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM Rider r WHERE r.id = :id")
    Optional<Rider> findByIdForUpdate(@Param("id") UUID id);

    @Modifying
    @Query("UPDATE Rider r SET r.lastLocationAt = :ts, r.availabilityStatus = CASE WHEN (r.activeOrderCount + r.reservedOfferCount) >= r.capacity THEN com.tomato.rider.entity.RiderAvailabilityStatus.BUSY ELSE com.tomato.rider.entity.RiderAvailabilityStatus.ONLINE END WHERE r.id = :id")
    int touchLocationAndMarkOnline(@Param("id") UUID id, @Param("ts") Instant ts);

    @Modifying
    @Query("UPDATE Rider r SET r.availabilityStatus = com.tomato.rider.entity.RiderAvailabilityStatus.OFFLINE WHERE r.id IN :ids AND (r.lastLocationAt IS NULL OR r.lastLocationAt <= :cutoff)")
    int markOfflineByIds(@Param("ids") List<UUID> ids, @Param("cutoff") Instant cutoff);

    interface Supply {
        UUID getId();
        int getSlots();
    }

    // Demo orders and demo riders can only match within the same run.
    @Query(value = """
            SELECT r.id AS id, r.capacity-r.active_order_count-r.reserved_offer_count AS slots
            FROM riders r LEFT JOIN delivery_demos d ON d.rider_id=r.id
            WHERE r.id IN (:ids) AND r.availability_status='ONLINE'
              AND r.active_order_count+r.reserved_offer_count < r.capacity
              AND d.id IS NOT DISTINCT FROM (SELECT id FROM delivery_demos WHERE order_id=:orderId)
            """, nativeQuery = true)
    List<Supply> available(@Param("ids") List<UUID> ids, @Param("orderId") UUID orderId);

    long countByAvailabilityStatus(RiderAvailabilityStatus status);
}
