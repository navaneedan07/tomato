package com.tomato.dispatch.service;

import com.tomato.location.dto.NearbyRider;
import com.tomato.order.entity.Order;
import com.tomato.order.entity.OrderStatus;
import com.tomato.tracking.service.EtaCalculator;
import java.util.List;
import java.util.UUID;

/** Small exhaustive search: two overlapping deliveries, each pickup before its drop. */
public record BatchRoute(UUID partner, String sequence, double extraKm, double savedKm, int addedSeconds) {
    private record Stop(double lat, double lng) {
        double to(Stop other) { return EtaCalculator.haversineKm(lat, lng, other.lat, other.lng); }
    }

    public static BatchRoute best(NearbyRider rider, Order active, Order next, double maxExtra, double speed) {
        Stop start = new Stop(rider.latitude(), rider.longitude());
        Stop[] stops = {
            new Stop(active.getPickupLatitude(), active.getPickupLongitude()),
            new Stop(active.getDeliveryLatitude(), active.getDeliveryLongitude()),
            new Stop(next.getPickupLatitude(), next.getPickupLongitude()),
            new Stop(next.getDeliveryLatitude(), next.getDeliveryLongitude())
        };
        boolean picked = active.getStatus() == OrderStatus.PICKED_UP;
        double original = picked ? start.to(stops[1]) : start.to(stops[0]) + stops[0].to(stops[1]);
        double independent = start.to(stops[2]) + stops[2].to(stops[3]);
        List<String> options = picked ? List.of("CBD", "CDB") : List.of("ACBD","ACDB","CABD","CADB");
        BatchRoute best = null;
        for (String sequence : options) {
            Stop last = start;
            double distance = 0, existingDrop = 0, newDrop = 0;
            for (char code : sequence.toCharArray()) {
                Stop current = stops[code - 'A'];
                distance += last.to(current);
                if (code == 'B') existingDrop = distance;
                if (code == 'D') newDrop = distance;
                last = current;
            }
            double extra = Math.max(0, distance - original);
            double saved = original + independent - distance;
            int added = (int) Math.ceil(Math.max(0, Math.max(existingDrop - original, newDrop - independent))
                    * 3600 / Math.max(1, speed));
            if (extra > maxExtra || added > 300 || saved <= 0) continue;
            if (best == null || extra < best.extraKm()) {
                best = new BatchRoute(active.getId(), sequence, extra, saved, added);
            }
        }
        return best;
    }
}
