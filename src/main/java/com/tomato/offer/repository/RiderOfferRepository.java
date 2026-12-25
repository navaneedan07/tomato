package com.tomato.offer.repository;

import com.tomato.offer.entity.OfferStatus;
import com.tomato.offer.entity.RiderOffer;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RiderOfferRepository extends JpaRepository<RiderOffer, UUID> {
    List<RiderOffer> findTop200ByOrderByCreatedAtDesc();

    // Avoid caching an unlocked offer entity before the order and rider locks are acquired.
    interface OfferKeys {
        UUID getOrderId();
        UUID getRiderId();
    }

    @Query("SELECT o.orderId AS orderId, o.riderId AS riderId FROM RiderOffer o WHERE o.id = :id")
    Optional<OfferKeys> findKeys(@Param("id") UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT o FROM RiderOffer o WHERE o.id = :id")
    Optional<RiderOffer> findByIdForUpdate(@Param("id") UUID id);

    Optional<RiderOffer> findByOrderIdAndOfferStatus(UUID orderId, OfferStatus status);

    @Query("SELECT o FROM RiderOffer o WHERE o.riderId = :riderId AND o.offerStatus = com.tomato.offer.entity.OfferStatus.PENDING AND o.expiresAt > :now ORDER BY o.createdAt ASC")
    List<RiderOffer> findValidPendingByRiderId(@Param("riderId") UUID riderId, @Param("now") Instant now);

    @Query("SELECT o.id FROM RiderOffer o WHERE o.offerStatus = com.tomato.offer.entity.OfferStatus.PENDING AND o.expiresAt <= :now ORDER BY o.expiresAt ASC")
    List<UUID> findExpiredPendingOfferIds(@Param("now") Instant now);

    @Query("SELECT DISTINCT o.riderId FROM RiderOffer o WHERE o.orderId = :orderId AND o.createdAt >= :since")
    List<UUID> findDistinctRiderIdsByOrderId(@Param("orderId") UUID orderId, @Param("since") Instant since);

    List<RiderOffer> findByOrderIdOrderByCreatedAtAsc(UUID orderId);

    long countByOfferStatus(OfferStatus status);
}
