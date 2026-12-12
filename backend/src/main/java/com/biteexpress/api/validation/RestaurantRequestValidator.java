package com.biteexpress.api.validation;

import com.biteexpress.api.dto.RestaurantSearchRequest;
import com.biteexpress.api.model.RestaurantDocument;

public interface RestaurantRequestValidator {
    void validateSearch(RestaurantSearchRequest request);

    RestaurantDocument.GeoPoint validateAndBuildLocation(Double latitude, Double longitude, Integer countryCode);
}
