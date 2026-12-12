package com.biteexpress.api.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

public record RestaurantSearchRequest(
        String name,
        String city,
        String cuisine,
        String keyword,
        @DecimalMin("0.0") @DecimalMax("5.0") Double minRating,
        @Min(1) Integer maxCostForTwo,
        String currency,
        @DecimalMin("-90.0") @DecimalMax("90.0") Double latitude,
        @DecimalMin("-180.0") @DecimalMax("180.0") Double longitude,
        @DecimalMin("0.0") Double maxDistanceKm,
        String sort,
        String order,
        @Min(0) @Max(1000) Integer page,
        @Min(1) @Max(100) Integer limit
) {
    public RestaurantSearchRequest(
            String name,
            String city,
            String cuisine,
            String keyword,
            Double minRating,
            Integer maxCostForTwo,
            Double latitude,
            Double longitude,
            Double maxDistanceKm,
            String sort,
            String order,
            Integer page,
            Integer limit
    ) {
        this(name, city, cuisine, keyword, minRating, maxCostForTwo, null,
                latitude, longitude, maxDistanceKm, sort, order, page, limit);
    }

    public int pageOrDefault() { return page == null ? 0 : page; }
    public int limitOrDefault() { return limit == null ? 20 : limit; }
}
