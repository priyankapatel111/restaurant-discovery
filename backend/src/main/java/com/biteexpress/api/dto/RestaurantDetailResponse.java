package com.biteexpress.api.dto;

import java.util.List;

public record RestaurantDetailResponse(
        String id,
        String name,
        String address,
        String city,
        String locality,
        String localityVerbose,
        String country,
        Integer countryCode,
        Double latitude,
        Double longitude,
        List<String> cuisines,
        Integer averageCostForTwo,
        String currency,
        Integer priceRange,
        boolean tableBooking,
        boolean onlineDelivery,
        boolean deliveringNow,
        boolean switchToOrderMenu,
        double averageRating,
        int votes,
        String ratingColor,
        String ratingText
) {
    public RestaurantDetailResponse {
        cuisines = cuisines == null ? List.of() : List.copyOf(cuisines);
    }
}
