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
    @Query("UPDATE Rider r SET r.availabilityStatus = com.tomato.rider.entity.RiderAvailabilityStatus.OFFLINE WHERE r.id IN :ids")
    int markOfflineByIds(@Param("ids") List<UUID> ids);

    @Query("""
            SELECT r.id FROM Rider r WHERE r.id IN :ids
              AND r.availabilityStatus = com.tomato.rider.entity.RiderAvailabilityStatus.ONLINE
              AND r.activeOrderCount + r.reservedOfferCount < r.capacity
            """)
    List<UUID> findAvailableIds(@Param("ids") List<UUID> ids);

    long countByAvailabilityStatus(RiderAvailabilityStatus status);
}
