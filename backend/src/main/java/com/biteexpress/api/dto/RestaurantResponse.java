package com.biteexpress.api.dto;

import java.util.List;

public record RestaurantResponse(
        String id,
        String name,
        String address,
        String city,
        String country,
        List<String> cuisines,
        double averageRating,
        Double distanceKm
) {
    public RestaurantResponse {
        cuisines = cuisines == null ? List.of() : List.copyOf(cuisines);
    }
}
