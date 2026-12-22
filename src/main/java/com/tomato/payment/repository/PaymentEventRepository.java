package com.tomato.payment.repository;

import com.tomato.payment.entity.PaymentEvent;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PaymentEventRepository extends JpaRepository<PaymentEvent, UUID> {
    List<PaymentEvent> findTop200ByOrderByReceivedAtDesc();
    Optional<PaymentEvent> findByProviderEventId(String providerEventId);
    boolean existsByProviderEventId(String providerEventId);
    List<PaymentEvent> findByOrderIdOrderByReceivedAtAsc(UUID orderId);
}
