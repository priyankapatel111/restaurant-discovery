package com.biteexpress.api.mapper.impl;

import com.biteexpress.api.dto.CreateRestaurantRequest;
import com.biteexpress.api.dto.RestaurantDetailResponse;
import com.biteexpress.api.dto.RestaurantResponse;
import com.biteexpress.api.mapper.RestaurantMapper;
import com.biteexpress.api.model.RestaurantDocument;
import com.biteexpress.api.util.RestaurantTextNormalizer;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class RestaurantMapperImpl implements RestaurantMapper {

    @Override
    public RestaurantDocument toNewDocument(
            String id,
            String tenantId,
            CreateRestaurantRequest request,
            RestaurantDocument.GeoPoint location) {
        List<RestaurantDocument.CuisineRef> cuisines = RestaurantTextNormalizer.parseCuisineList(request.cuisines());
        String currency = (request.currency() != null && !request.currency().isBlank())
                ? RestaurantTextNormalizer.normalizeCurrencyFilter(request.currency())
                : null;

        return RestaurantDocument.create(
                id,
                tenantId,
                RestaurantDocument.CURRENT_SCHEMA_VERSION,
                RestaurantTextNormalizer.repairCsvText(request.name()),
                RestaurantTextNormalizer.repairCsvText(request.address()),
                RestaurantTextNormalizer.repairCsvText(request.city()),
                RestaurantTextNormalizer.repairCsvText(request.locality()),
                RestaurantTextNormalizer.repairCsvText(request.localityVerbose()),
                RestaurantTextNormalizer.repairCsvText(request.country()),
                request.countryCode(),
                location,
                cuisines,
                new RestaurantDocument.Pricing(request.averageCostForTwo(), currency, request.priceRange()),
                new RestaurantDocument.Operations(
                        request.tableBooking(),
                        request.onlineDelivery(),
                        request.deliveringNow(),
                        request.switchToOrderMenu()),
                new RestaurantDocument.Rating(
                        request.averageRating(),
                        request.votes(),
                        RestaurantTextNormalizer.repairCsvText(request.ratingColor()),
                        RestaurantTextNormalizer.repairCsvText(request.ratingText())),
                List.of()
        );
    }

    @Override
    public RestaurantResponse toResponse(RestaurantDocument restaurant, Double distanceMeters) {
        return new RestaurantResponse(
                restaurant.id(),
                restaurant.name(),
                restaurant.address(),
                restaurant.city(),
                restaurant.country(),
                extractCuisineNames(restaurant.cuisines()),
                restaurant.rating() == null ? 0 : restaurant.rating().average(),
                distanceMeters == null ? null : distanceMeters / 1000.0
        );
    }

    @Override
    public RestaurantDetailResponse toDetail(RestaurantDocument restaurant) {
        Double latitude = null;
        Double longitude = null;
        if (restaurant.location() != null
                && restaurant.location().coordinates() != null
                && restaurant.location().coordinates().size() >= 2) {
            longitude = restaurant.location().coordinates().get(0);
            latitude = restaurant.location().coordinates().get(1);
        }
        var pricing = restaurant.pricing();
        var ops = restaurant.operations();
        var rating = restaurant.rating();
        return new RestaurantDetailResponse(
                restaurant.id(),
                restaurant.name(),
                restaurant.address(),
                restaurant.city(),
                restaurant.locality(),
                restaurant.localityVerbose(),
                restaurant.country(),
                restaurant.countryCode(),
                latitude,
                longitude,
                extractCuisineNames(restaurant.cuisines()),
                pricing == null ? null : pricing.averageCostForTwo(),
                pricing == null ? null : pricing.currency(),
                pricing == null ? null : pricing.priceRange(),
                ops != null && ops.tableBooking(),
                ops != null && ops.onlineDelivery(),
                ops != null && ops.deliveringNow(),
                ops != null && ops.switchToOrderMenu(),
                rating == null ? 0 : rating.average(),
                rating == null ? 0 : rating.votes(),
                rating == null ? null : rating.color(),
                rating == null ? null : rating.text()
        );
    }

    private List<String> extractCuisineNames(List<RestaurantDocument.CuisineRef> cuisines) {
        return cuisines == null
                ? List.of()
                : cuisines.stream().map(RestaurantDocument.CuisineRef::name).toList();
    }
}
