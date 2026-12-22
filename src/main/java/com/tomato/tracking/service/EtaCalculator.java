package com.tomato.tracking.service;

import com.tomato.config.AppProperties;
import com.tomato.order.entity.Order;
import com.tomato.order.entity.OrderStatus;
import org.springframework.stereotype.Service;

/**
 * Straight-line baseline ETA calculator using Haversine distance and a configurable
 * average urban rider speed. This is an estimated baseline, not road-network routing.
 */
@Service
public class EtaCalculator {

    private static final double EARTH_RADIUS_KM = 6371.0;

    private final AppProperties properties;

    public EtaCalculator(AppProperties properties) {
        this.properties = properties;
    }

    public Long calculateEtaSeconds(Order order, Double riderLat, Double riderLng) {
        if (order.getStatus() == OrderStatus.DELIVERED) {
            return 0L;
        }
        if (order.getStatus() == OrderStatus.CANCELLED || riderLat == null || riderLng == null) {
            return null;
        }

        double speedKmh = Math.max(1.0, properties.getTracking().getDefaultSpeedKmh());
        double remainingKm;

        if (order.getStatus() == OrderStatus.PICKED_UP) {
            remainingKm = haversineKm(riderLat, riderLng, order.getDeliveryLatitude(), order.getDeliveryLongitude());
        } else {
            double toPickup = haversineKm(riderLat, riderLng, order.getPickupLatitude(), order.getPickupLongitude());
            double pickupToDelivery = haversineKm(order.getPickupLatitude(), order.getPickupLongitude(),
                    order.getDeliveryLatitude(), order.getDeliveryLongitude());
            remainingKm = toPickup + pickupToDelivery;
        }

        double hours = remainingKm / speedKmh;
        return Math.max(30L, Math.round(hours * 3600.0));
    }

    public static double haversineKm(double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
        return EARTH_RADIUS_KM * c;
    }
}
