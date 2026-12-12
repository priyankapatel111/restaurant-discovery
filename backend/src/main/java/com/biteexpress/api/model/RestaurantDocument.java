package com.biteexpress.api.model;

import com.biteexpress.api.util.RestaurantTextNormalizer;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.util.ArrayList;
import java.util.List;

@Document(collection = "restaurants")
public record RestaurantDocument(
        @Id String id,
        String tenantId,
        Integer schemaVersion,
        String name,
        String address,
        String city,
        String locality,
        String localityVerbose,
        String country,
        Integer countryCode,
        GeoPoint location,
        List<CuisineRef> cuisines,
        Pricing pricing,
        Operations operations,
        Rating rating,
        List<String> dataQualityFlags,
        String nameNormalized,
        String cityNormalized,
        String primaryCuisineNormalized,
        List<String> nameTokens,
        List<String> cuisineSlugs,
        List<String> cuisineTokens,
        List<String> searchTokens
) {
    public static final String DEFAULT_TENANT_ID = "biteexpress";
    public static final int CURRENT_SCHEMA_VERSION = 1;

    public static RestaurantDocument create(
            String id,
            String name,
            String address,
            String city,
            String locality,
            String localityVerbose,
            String country,
            Integer countryCode,
            GeoPoint location,
            List<CuisineRef> cuisines,
            Pricing pricing,
            Operations operations,
            Rating rating
    ) {
        return create(
                id, DEFAULT_TENANT_ID, CURRENT_SCHEMA_VERSION,
                name, address, city, locality, localityVerbose, country, countryCode,
                location, cuisines, pricing, operations, rating, List.of()
        );
    }

    public static RestaurantDocument create(
            String id,
            String tenantId,
            int schemaVersion,
            String name,
            String address,
            String city,
            String locality,
            String localityVerbose,
            String country,
            Integer countryCode,
            GeoPoint location,
            List<CuisineRef> cuisines,
            Pricing pricing,
            Operations operations,
            Rating rating
    ) {
        return create(
                id, tenantId, schemaVersion,
                name, address, city, locality, localityVerbose, country, countryCode,
                location, cuisines, pricing, operations, rating, List.of()
        );
    }

    /**
     * Convenience factory that populates tenant, schema version, data-quality flags, and normalized index fields.
     */
    public static RestaurantDocument create(
            String id,
            String tenantId,
            int schemaVersion,
            String name,
            String address,
            String city,
            String locality,
            String localityVerbose,
            String country,
            Integer countryCode,
            GeoPoint location,
            List<CuisineRef> cuisines,
            Pricing pricing,
            Operations operations,
            Rating rating,
            List<String> extraQualityFlags
    ) {
        String safeTenant = (tenantId == null || tenantId.isBlank()) ? DEFAULT_TENANT_ID : tenantId.trim();
        List<CuisineRef> safeCuisines = cuisines == null ? List.of() : cuisines;
        String primaryCuisine = safeCuisines.isEmpty()
                ? ""
                : RestaurantTextNormalizer.normalizeForSearch(safeCuisines.getFirst().name());

        List<String> qualityFlags = computeQualityFlags(location, safeCuisines, pricing, rating, extraQualityFlags);

        return new RestaurantDocument(
                id,
                safeTenant,
                schemaVersion,
                name,
                address,
                city,
                locality,
                localityVerbose,
                country,
                countryCode,
                location,
                safeCuisines,
                pricing,
                operations,
                rating,
                qualityFlags,
                RestaurantTextNormalizer.normalizeForSearch(name),
                RestaurantTextNormalizer.normalizeForSearch(city),
                primaryCuisine,
                RestaurantTextNormalizer.tokenize(name),
                RestaurantTextNormalizer.extractCuisineSlugs(safeCuisines),
                RestaurantTextNormalizer.extractCuisineTokens(safeCuisines),
                RestaurantTextNormalizer.buildSearchTokens(name, city, locality, safeCuisines)
        );
    }

    private static List<String> computeQualityFlags(
            GeoPoint location,
            List<CuisineRef> cuisines,
            Pricing pricing,
            Rating rating,
            List<String> extraFlags
    ) {
        List<String> flags = new ArrayList<>();
        if (extraFlags != null) {
            flags.addAll(extraFlags);
        }
        if (location == null && !flags.contains("SUSPECT_COORDINATES")) {
            flags.add("MISSING_LOCATION");
        }
        if (cuisines == null || cuisines.isEmpty()) {
            flags.add("MISSING_CUISINES");
        }
        if (pricing == null || pricing.averageCostForTwo() == null || pricing.averageCostForTwo() <= 0) {
            flags.add("UNKNOWN_COST");
        }
        if (rating == null || !rating.rated()) {
            flags.add("UNRATED");
        }
        return flags.stream().distinct().toList();
    }

    public record GeoPoint(String type, List<Double> coordinates) {}
    public record CuisineRef(String id, String name) {}
    public record Pricing(Integer averageCostForTwo, String currency, Integer priceRange) {}
    public record Operations(boolean tableBooking, boolean onlineDelivery,
                             boolean deliveringNow, boolean switchToOrderMenu) {}
    public record Rating(double average, int votes, String color, String text, boolean rated) {
        public Rating(double average, int votes, String color, String text) {
            this(average, votes, color, text, isRated(average, text));
        }

        public static boolean isRated(double average, String text) {
            if (average <= 0.0) {
                return false;
            }
            return text == null || !"Not rated".equalsIgnoreCase(text.trim());
        }
    }
}
