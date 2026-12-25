package com.tomato.restaurant.repository;

import com.tomato.restaurant.entity.Restaurant;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface RestaurantRepository extends JpaRepository<Restaurant, UUID> {
    @org.springframework.data.jpa.repository.Query(value = """
        SELECT r.* FROM restaurants r WHERE NOT EXISTS
            (SELECT 1 FROM delivery_demos d WHERE d.restaurant_id=r.id)
        """, nativeQuery = true)
    java.util.List<Restaurant> visibleRestaurants();

    Optional<Restaurant> findByUserId(UUID userId);
}
