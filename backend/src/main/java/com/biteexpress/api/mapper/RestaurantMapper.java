package com.biteexpress.api.mapper;

import com.biteexpress.api.dto.CreateRestaurantRequest;
import com.biteexpress.api.dto.RestaurantDetailResponse;
import com.biteexpress.api.dto.RestaurantResponse;
import com.biteexpress.api.model.RestaurantDocument;

public interface RestaurantMapper {
    RestaurantDocument toNewDocument(
            String id,
            String tenantId,
            CreateRestaurantRequest request,
            RestaurantDocument.GeoPoint location);

    RestaurantResponse toResponse(RestaurantDocument restaurant, Double distanceMeters);

    RestaurantDetailResponse toDetail(RestaurantDocument restaurant);
}
