package com.tomato.offer.service;

import com.tomato.config.AppProperties;
import com.tomato.dispatch.dto.DispatchMessage;
import com.tomato.dispatch.service.DispatchPublisher;
import com.tomato.offer.entity.OfferStatus;
import com.tomato.offer.entity.RiderOffer;
import com.tomato.offer.repository.RiderOfferRepository;
import com.tomato.order.entity.Order;
import com.tomato.order.entity.OrderStatus;
import com.tomato.order.repository.OrderRepository;
import com.tomato.rider.entity.Rider;
import com.tomato.rider.repository.RiderRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Component
public class OfferExpiryProcessor {

    private static final Logger log = LoggerFactory.getLogger(OfferExpiryProcessor.class);

    private final RiderOfferRepository offerRepository;
    private final OrderRepository orderRepository;
    private final RiderRepository riderRepository;
    private final DispatchPublisher dispatchPublisher;
    private final AppProperties properties;
    private final TransactionTemplate transactionTemplate;

    public OfferExpiryProcessor(RiderOfferRepository offerRepository,
                                OrderRepository orderRepository,
                                RiderRepository riderRepository,
                                DispatchPublisher dispatchPublisher,
                                AppProperties properties,
                                PlatformTransactionManager transactionManager) {
        this.offerRepository = offerRepository;
        this.orderRepository = orderRepository;
        this.riderRepository = riderRepository;
        this.dispatchPublisher = dispatchPublisher;
        this.properties = properties;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    @Scheduled(fixedDelayString = "1000")
    public void processExpiredOffers() {
        if (!properties.getDispatch().isWorkerEnabled()) {
            return;
        }
        List<UUID> expiredIds = offerRepository.findExpiredPendingOfferIds(Instant.now());
        for (UUID offerId : expiredIds) {
            try {
                expireOffer(offerId);
            } catch (Exception ex) {
                log.warn("Error expiring offer {}: {}", offerId, ex.getMessage());
            }
        }
    }

    public boolean expireOffer(UUID offerId) {
        UUID orderToRedispatch = transactionTemplate.execute(status -> {
            var meta = offerRepository.findKeys(offerId).orElse(null);
            if (meta == null) {
                return null;
            }

            // Canonical lock order: Order -> Rider -> Offer
            Order order = orderRepository.findByIdForUpdate(meta.getOrderId()).orElse(null);
            Rider rider = riderRepository.findByIdForUpdate(meta.getRiderId()).orElse(null);
            RiderOffer offer = offerRepository.findByIdForUpdate(offerId).orElse(null);

            Instant now = Instant.now();
            if (offer == null || offer.getOfferStatus() != OfferStatus.PENDING || offer.getExpiresAt().isAfter(now)) {
                return null;
            }

            offer.setOfferStatus(OfferStatus.EXPIRED);
            offer.setRespondedAt(now);
            offerRepository.save(offer);

            if (rider != null && rider.getReservedOfferCount() > 0) {
                rider.setReservedOfferCount(rider.getReservedOfferCount() - 1);
                rider.refreshAvailabilityAfterCountChange();
                riderRepository.save(rider);
            }

            log.info("Expired offer={} for order={} rider={}", offerId, meta.getOrderId(), meta.getRiderId());
            if (order != null && order.getStatus() == OrderStatus.READY && order.getAssignedRiderId() == null) {
                return order.getId();
            }
            return null;
        });

        if (orderToRedispatch != null) {
            dispatchPublisher.publishDispatch(new DispatchMessage(
                    orderToRedispatch,
                    1,
                    properties.getDispatch().getInitialRadiusKm()
            ));
            return true;
        }
        return false;
    }
}
