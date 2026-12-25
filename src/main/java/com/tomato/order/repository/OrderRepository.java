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

    @Query("""
        select o.id from Order o where (cast(:customer as uuid) is null or o.customerId=:customer)
        and (cast(:restaurant as uuid) is null or o.restaurantId=:restaurant)
        and (cast(:rider as uuid) is null or o.assignedRiderId=:rider)
        and (cast(:status as string) is null or o.status=:status)
        order by o.createdAt desc, o.id desc
        """)
    List<UUID> pageIds(@Param("customer") UUID customer, @Param("restaurant") UUID restaurant,
                       @Param("rider") UUID rider, @Param("status") OrderStatus status,
                       org.springframework.data.domain.Pageable page);

    @Query("select o from Order o left join fetch o.items where o.id in :ids order by o.createdAt desc, o.id desc")
    List<Order> fetchPage(@Param("ids") List<UUID> ids);

    long countByStatus(OrderStatus status);

    long countByStatusAndAssignedRiderIdIsNull(OrderStatus status);

    long countByStatusIn(Collection<OrderStatus> statuses);
}
