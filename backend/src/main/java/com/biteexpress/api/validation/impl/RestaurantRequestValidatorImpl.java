package com.biteexpress.api.validation.impl;

import com.biteexpress.api.dto.RestaurantSearchRequest;
import com.biteexpress.api.model.RestaurantDocument;
import com.biteexpress.api.util.RestaurantTextNormalizer;
import com.biteexpress.api.validation.RestaurantRequestValidator;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;
import java.util.Set;

@Component
public class RestaurantRequestValidatorImpl implements RestaurantRequestValidator {
    private static final Set<String> SUPPORTED_SORTS = Set.of(
            "rating", "averagerating", "name", "city", "cuisines", "cuisine",
            "cost", "averagecostfortwo", "distance"
    );
    private static final Set<String> SUPPORTED_ORDERS = Set.of("asc", "desc");

    @Override
    public void validateSearch(RestaurantSearchRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Search request must not be null");
        }
        boolean hasLatitude = request.latitude() != null;
        boolean hasLongitude = request.longitude() != null;
        if (hasLatitude != hasLongitude) {
            throw new IllegalArgumentException("latitude and longitude must be provided together");
        }
        if (request.maxDistanceKm() != null && !hasLatitude) {
            throw new IllegalArgumentException("maxDistanceKm requires latitude and longitude");
        }
        if ("distance".equalsIgnoreCase(request.sort()) && !hasLatitude) {
            throw new IllegalArgumentException("sort=distance requires latitude and longitude");
        }
        if (hasText(request.sort()) && !SUPPORTED_SORTS.contains(request.sort().trim().toLowerCase(Locale.ROOT))) {
            throw new IllegalArgumentException("Unsupported sort field: " + request.sort());
        }
        if (hasText(request.order()) && !SUPPORTED_ORDERS.contains(request.order().trim().toLowerCase(Locale.ROOT))) {
            throw new IllegalArgumentException("order must be asc or desc");
        }
        boolean costSort = "cost".equalsIgnoreCase(request.sort())
                || "averagecostfortwo".equalsIgnoreCase(request.sort());
        if ((request.maxCostForTwo() != null || costSort) && !hasText(request.currency())) {
            throw new IllegalArgumentException(
                    "currency is required when filtering by maxCostForTwo or sorting by cost");
        }
    }

    @Override
    public RestaurantDocument.GeoPoint validateAndBuildLocation(Double latitude, Double longitude, Integer countryCode) {
        if (latitude == null && longitude == null) {
            return null;
        }
        if (latitude == null || longitude == null) {
            throw new IllegalArgumentException("latitude and longitude must be provided together");
        }
        RestaurantTextNormalizer.CoordinateStatus status =
                RestaurantTextNormalizer.evaluateCoordinates(latitude, longitude, countryCode);
        if (status == RestaurantTextNormalizer.CoordinateStatus.PLACEHOLDER_ZERO) {
            throw new IllegalArgumentException("latitude and longitude cannot be 0.0");
        }
        if (status == RestaurantTextNormalizer.CoordinateStatus.INVALID) {
            throw new IllegalArgumentException("latitude and longitude must be valid finite coordinates");
        }
        if (status == RestaurantTextNormalizer.CoordinateStatus.SUSPECT_OUT_OF_COUNTRY) {
            throw new IllegalArgumentException(
                    "latitude and longitude lie outside the expected bounds for countryCode=" + countryCode);
        }
        return new RestaurantDocument.GeoPoint("Point", List.of(longitude, latitude));
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
