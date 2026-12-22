package com.tomato.order.repository;

import com.tomato.order.entity.Order;
import com.tomato.order.entity.OrderStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface OrderRepository extends JpaRepository<Order, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT o FROM Order o WHERE o.id = :id")
    Optional<Order> findByIdForUpdate(@Param("id") UUID id);

    @Query("SELECT o FROM Order o LEFT JOIN FETCH o.items WHERE o.id = :id")
    Optional<Order> findByIdWithItems(@Param("id") UUID id);

    List<Order> findByAssignedRiderIdInAndStatusIn(Collection<UUID> riderIds, Collection<OrderStatus> statuses);

    List<Order> findByAssignedRiderIdAndStatusIn(UUID riderId, Collection<OrderStatus> statuses);

    @Query("SELECT DISTINCT o FROM Order o LEFT JOIN FETCH o.items WHERE o.customerId = :customerId ORDER BY o.createdAt DESC")
    List<Order> findByCustomerIdWithItems(@Param("customerId") UUID customerId);

    @Query("SELECT DISTINCT o FROM Order o LEFT JOIN FETCH o.items WHERE o.restaurantId = :restaurantId ORDER BY o.createdAt DESC")
    List<Order> findByRestaurantIdWithItems(@Param("restaurantId") UUID restaurantId);

    @Query("SELECT DISTINCT o FROM Order o LEFT JOIN FETCH o.items WHERE o.assignedRiderId = :riderId ORDER BY o.createdAt DESC")
    List<Order> findByAssignedRiderIdWithItems(@Param("riderId") UUID riderId);

    @Query("SELECT DISTINCT o FROM Order o LEFT JOIN FETCH o.items ORDER BY o.createdAt DESC")
    List<Order> findAllWithItemsOrderByCreatedAtDesc();

    long countByStatus(OrderStatus status);

    long countByStatusAndAssignedRiderIdIsNull(OrderStatus status);

    long countByStatusIn(Collection<OrderStatus> statuses);
}
