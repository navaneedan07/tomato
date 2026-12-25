package com.tomato.restaurant.controller;

import com.tomato.restaurant.entity.Restaurant;
import com.tomato.restaurant.repository.RestaurantRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/restaurants")
@Tag(name = "Restaurants", description = "Restaurant directory endpoints")
public class RestaurantController {

    private final RestaurantRepository restaurantRepository;

    public RestaurantController(RestaurantRepository restaurantRepository) {
        this.restaurantRepository = restaurantRepository;
    }

    public record RestaurantSummary(UUID id, String name, double latitude, double longitude) {
        static RestaurantSummary from(Restaurant r) {
            return new RestaurantSummary(r.getId(), r.getName(), r.getLatitude(), r.getLongitude());
        }
    }

    @GetMapping
    @Operation(summary = "List available restaurants")
    public ResponseEntity<List<RestaurantSummary>> listRestaurants() {
        List<RestaurantSummary> list = restaurantRepository.visibleRestaurants().stream()
                .map(RestaurantSummary::from)
                .toList();
        return ResponseEntity.ok(list);
    }
}
