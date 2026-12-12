package com.biteexpress.api.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;

import java.util.List;

public record CreateRestaurantRequest(
        @NotBlank String name,
        @NotBlank String address,
        @NotBlank String city,
        String locality,
        String localityVerbose,
        @NotBlank String country,
        @Positive Integer countryCode,
        @DecimalMin("-90.0") @DecimalMax("90.0") Double latitude,
        @DecimalMin("-180.0") @DecimalMax("180.0") Double longitude,
        List<String> cuisines,
        @Positive Integer averageCostForTwo,
        String currency,
        @Min(1) @Max(4) Integer priceRange,
        boolean tableBooking,
        boolean onlineDelivery,
        boolean deliveringNow,
        boolean switchToOrderMenu,
        @DecimalMin("0.0") @DecimalMax("5.0") double averageRating,
        @PositiveOrZero int votes,
        String ratingColor,
        String ratingText
) {
    public CreateRestaurantRequest {
        cuisines = cuisines == null ? null : List.copyOf(cuisines);
    }
}
