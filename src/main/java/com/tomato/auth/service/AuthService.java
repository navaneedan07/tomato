package com.tomato.auth.service;

import com.tomato.auth.dto.AuthResponse;
import com.tomato.auth.dto.LoginRequest;
import com.tomato.auth.dto.RegisterRequest;
import com.tomato.auth.entity.User;
import com.tomato.auth.entity.UserRole;
import com.tomato.auth.repository.UserRepository;
import com.tomato.common.exception.BadRequestException;
import com.tomato.common.exception.ConflictException;
import com.tomato.common.exception.UnauthorizedException;
import com.tomato.customer.entity.Customer;
import com.tomato.customer.repository.CustomerRepository;
import com.tomato.restaurant.entity.Restaurant;
import com.tomato.restaurant.repository.RestaurantRepository;
import com.tomato.rider.entity.Rider;
import com.tomato.rider.entity.RiderAvailabilityStatus;
import com.tomato.rider.repository.RiderRepository;
import com.tomato.security.JwtService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

@Service
public class AuthService {

    private final UserRepository userRepository;
    private final CustomerRepository customerRepository;
    private final RestaurantRepository restaurantRepository;
    private final RiderRepository riderRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    public AuthService(UserRepository userRepository,
                       CustomerRepository customerRepository,
                       RestaurantRepository restaurantRepository,
                       RiderRepository riderRepository,
                       PasswordEncoder passwordEncoder,
                       JwtService jwtService) {
        this.userRepository = userRepository;
        this.customerRepository = customerRepository;
        this.restaurantRepository = restaurantRepository;
        this.riderRepository = riderRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
    }

    @Transactional
    public AuthResponse register(RegisterRequest request) {
        if (request.role() == UserRole.ADMIN) {
            throw new BadRequestException("Admin accounts require provisioning");
        }
        String normalizedEmail = request.email().trim().toLowerCase();
        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            throw new ConflictException("Email is already registered");
        }

        Instant now = Instant.now();
        UUID userId = UUID.randomUUID();
        User user = new User(userId, normalizedEmail, passwordEncoder.encode(request.password()), request.role(), now);
        userRepository.save(user);

        UUID actorId = switch (request.role()) {
            case CUSTOMER -> {
                Customer customer = new Customer(UUID.randomUUID(), userId, request.name().trim(), request.phone(), now);
                customerRepository.save(customer);
                yield customer.getId();
            }
            case RESTAURANT -> {
                if (request.latitude() == null || request.longitude() == null) {
                    throw new BadRequestException("Restaurant registration requires latitude and longitude");
                }
                Restaurant restaurant = new Restaurant(UUID.randomUUID(), userId, request.name().trim(),
                        request.latitude(), request.longitude(), now);
                restaurantRepository.save(restaurant);
                yield restaurant.getId();
            }
            case RIDER -> {
                int cap = request.capacity() != null ? request.capacity() : 2;
                Rider rider = new Rider(UUID.randomUUID(), userId, request.name().trim(), cap,
                        RiderAvailabilityStatus.OFFLINE, now);
                riderRepository.save(rider);
                yield rider.getId();
            }
            case ADMIN -> throw new IllegalStateException("Admin registration is disabled");
        };

        String token = jwtService.generateToken(userId, actorId, normalizedEmail, request.role());
        return new AuthResponse(token, "Bearer", jwtService.getExpirationSeconds(), userId, actorId, normalizedEmail, request.role());
    }

    @Transactional(readOnly = true)
    public AuthResponse login(LoginRequest request) {
        String normalizedEmail = request.email().trim().toLowerCase();
        // Legacy evaluation batches had a shared password. Their issued JWTs still work.
        if (normalizedEmail.matches("eval-(rider|restaurant|customer)-[0-9a-f]{8}-[0-9]+@tomato[.]local")) {
            throw new UnauthorizedException("Invalid email or password");
        }
        User user = userRepository.findByEmailIgnoreCase(normalizedEmail)
                .orElseThrow(() -> new UnauthorizedException("Invalid email or password"));

        if (!user.isEnabled() || !passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw new UnauthorizedException("Invalid email or password");
        }

        UUID actorId = resolveActorId(user);
        String token = jwtService.generateToken(user.getId(), actorId, user.getEmail(), user.getRole());
        return new AuthResponse(token, "Bearer", jwtService.getExpirationSeconds(),
                user.getId(), actorId, user.getEmail(), user.getRole());
    }

    private UUID resolveActorId(User user) {
        return switch (user.getRole()) {
            case CUSTOMER -> customerRepository.findByUserId(user.getId())
                    .map(Customer::getId).orElse(user.getId());
            case RESTAURANT -> restaurantRepository.findByUserId(user.getId())
                    .map(Restaurant::getId).orElse(user.getId());
            case RIDER -> riderRepository.findByUserId(user.getId())
                    .map(Rider::getId).orElse(user.getId());
            case ADMIN -> user.getId();
        };
    }
}
