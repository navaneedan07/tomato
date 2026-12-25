package com.tomato.location.service;

import com.tomato.config.AppProperties;
import com.tomato.rider.repository.RiderRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Component
public class RiderOfflineDetector {

    private static final Logger log = LoggerFactory.getLogger(RiderOfflineDetector.class);

    private final LocationService locationService;
    private final RiderRepository riderRepository;
    private final AppProperties properties;

    public RiderOfflineDetector(LocationService locationService,
                                RiderRepository riderRepository,
                                AppProperties properties) {
        this.locationService = locationService;
        this.riderRepository = riderRepository;
        this.properties = properties;
    }

    @Scheduled(fixedDelayString = "5000")
    @Transactional
    public void detectOfflineRiders() {
        if (!properties.getDispatch().isWorkerEnabled()) {
            return;
        }
        try {
            var cutoff = java.time.Instant.now().minusSeconds(properties.getLocation().getOfflineThresholdSeconds());
            List<UUID> staleRiders = locationService.evictStaleRiders();
            if (!staleRiders.isEmpty()) {
                riderRepository.markOfflineByIds(staleRiders, cutoff);
                log.info("Marked {} riders OFFLINE due to missing heartbeats (> {}s)",
                        staleRiders.size(), properties.getLocation().getOfflineThresholdSeconds());
            }
        } catch (Exception ex) {
            log.warn("Error during offline rider detection: {}", ex.getMessage());
        }
    }
}
