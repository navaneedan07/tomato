package com.tomato.dispatch.repository;

import com.tomato.dispatch.entity.AssignmentStatus;
import com.tomato.dispatch.entity.OrderAssignment;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface OrderAssignmentRepository extends JpaRepository<OrderAssignment, UUID> {
    Optional<OrderAssignment> findByOrderIdAndAssignmentStatus(UUID orderId, AssignmentStatus status);
    List<OrderAssignment> findByRiderIdAndAssignmentStatus(UUID riderId, AssignmentStatus status);
    long countByOrderIdAndAssignmentStatus(UUID orderId, AssignmentStatus status);
    long countByRiderIdAndAssignmentStatus(UUID riderId, AssignmentStatus status);
}
