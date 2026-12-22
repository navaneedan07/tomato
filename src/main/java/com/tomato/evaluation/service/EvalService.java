package com.tomato.evaluation.service;

import com.tomato.auth.entity.User;
import com.tomato.auth.entity.UserRole;
import com.tomato.auth.repository.UserRepository;
import com.tomato.customer.entity.Customer;
import com.tomato.customer.repository.CustomerRepository;
import com.tomato.evaluation.dto.EvalActorsRequest;
import com.tomato.evaluation.dto.EvalActorsResponse;
import com.tomato.location.service.LocationService;
import com.tomato.restaurant.entity.Restaurant;
import com.tomato.restaurant.repository.RestaurantRepository;
import com.tomato.rider.entity.Rider;
import com.tomato.rider.entity.RiderAvailabilityStatus;
import com.tomato.rider.repository.RiderRepository;
import com.tomato.security.JwtService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

@Service
@ConditionalOnProperty(name = "tomato.eval.enabled", havingValue = "true")
public class EvalService {

    private final UserRepository userRepository;
    private final RiderRepository riderRepository;
    private final RestaurantRepository restaurantRepository;
    private final CustomerRepository customerRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final LocationService locationService;

    public EvalService(UserRepository userRepository,
                       RiderRepository riderRepository,
                       RestaurantRepository restaurantRepository,
                       CustomerRepository customerRepository,
                       PasswordEncoder passwordEncoder,
                       JwtService jwtService,
                       LocationService locationService) {
        this.userRepository = userRepository;
        this.riderRepository = riderRepository;
        this.restaurantRepository = restaurantRepository;
        this.customerRepository = customerRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.locationService = locationService;
    }

    @Transactional
    public EvalActorsResponse createActors(EvalActorsRequest request) {
        Instant now = Instant.now();
        String batchId = UUID.randomUUID().toString().substring(0, 8);
        // Evaluation clients receive JWTs. Never give seeded users a public password.
        String defaultHash = passwordEncoder.encode(UUID.randomUUID().toString());
        double baseLat = request.near().lat();
        double baseLng = request.near().lng();
        int capacity = request.effectiveRiderCapacity();

        List<User> usersToSave = new ArrayList<>();
        List<Rider> ridersToSave = new ArrayList<>();
        List<Restaurant> restaurantsToSave = new ArrayList<>();
        List<Customer> customersToSave = new ArrayList<>();

        List<EvalActorsResponse.RiderActor> riderActors = new ArrayList<>();
        List<EvalActorsResponse.SimpleActor> restaurantActors = new ArrayList<>();
        List<EvalActorsResponse.SimpleActor> customerActors = new ArrayList<>();
        List<double[]> riderCoords = new ArrayList<>();

        for (int i = 0; i < request.riders(); i++) {
            UUID userId = UUID.randomUUID();
            UUID riderId = UUID.randomUUID();
            String email = "eval-rider-" + batchId + "-" + i + "@tomato.local";
            usersToSave.add(new User(userId, email, defaultHash, UserRole.RIDER, now));

            Rider rider = new Rider(riderId, userId, "Eval Rider " + i, capacity, RiderAvailabilityStatus.ONLINE, now);
            rider.setLastLocationAt(now);
            ridersToSave.add(rider);

            double lat = clampLat(baseLat + randomOffsetDegrees(0.015));
            double lng = clampLng(baseLng + randomOffsetDegrees(0.015));
            riderCoords.add(new double[]{lat, lng});

            String token = jwtService.generateToken(userId, riderId, email, UserRole.RIDER);
            riderActors.add(new EvalActorsResponse.RiderActor(riderId, token, capacity));
        }

        for (int i = 0; i < request.restaurants(); i++) {
            UUID userId = UUID.randomUUID();
            UUID restaurantId = UUID.randomUUID();
            String email = "eval-restaurant-" + batchId + "-" + i + "@tomato.local";
            usersToSave.add(new User(userId, email, defaultHash, UserRole.RESTAURANT, now));

            double lat = clampLat(baseLat + randomOffsetDegrees(0.010));
            double lng = clampLng(baseLng + randomOffsetDegrees(0.010));
            restaurantsToSave.add(new Restaurant(restaurantId, userId, "Eval Restaurant " + i, lat, lng, now));

            String token = jwtService.generateToken(userId, restaurantId, email, UserRole.RESTAURANT);
            restaurantActors.add(new EvalActorsResponse.SimpleActor(restaurantId, token));
        }

        for (int i = 0; i < request.customers(); i++) {
            UUID userId = UUID.randomUUID();
            UUID customerId = UUID.randomUUID();
            String email = "eval-customer-" + batchId + "-" + i + "@tomato.local";
            usersToSave.add(new User(userId, email, defaultHash, UserRole.CUSTOMER, now));
            customersToSave.add(new Customer(customerId, userId, "Eval Customer " + i, "+9190000" + String.format("%05d", i), now));

            String token = jwtService.generateToken(userId, customerId, email, UserRole.CUSTOMER);
            customerActors.add(new EvalActorsResponse.SimpleActor(customerId, token));
        }

        userRepository.saveAll(usersToSave);
        riderRepository.saveAll(ridersToSave);
        restaurantRepository.saveAll(restaurantsToSave);
        customerRepository.saveAll(customersToSave);

        for (int i = 0; i < ridersToSave.size(); i++) {
            double[] coords = riderCoords.get(i);
            locationService.seedOnlineRiderLocation(ridersToSave.get(i).getId(), coords[0], coords[1], now);
        }

        return new EvalActorsResponse(riderActors, restaurantActors, customerActors);
    }

    private double randomOffsetDegrees(double maxDelta) {
        return ThreadLocalRandom.current().nextDouble(-maxDelta, maxDelta);
    }

    private double clampLat(double lat) {
        return Math.max(-89.9, Math.min(89.9, lat));
    }

    private double clampLng(double lng) {
        return Math.max(-179.9, Math.min(179.9, lng));
    }
}
