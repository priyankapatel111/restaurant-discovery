package com.biteexpress.api.repository;

import com.biteexpress.api.dto.RestaurantSearchRequest;
import com.biteexpress.api.model.RestaurantDocument;

import java.util.List;
import java.util.Optional;

public interface RestaurantRepository {
    RestaurantDocument save(RestaurantDocument restaurant);

    void incrementCuisineCatalog(List<RestaurantDocument.CuisineRef> cuisines);

    void reconcileCuisineCatalog();

    default Optional<RestaurantDocument> findById(String id) {
        return findById(RestaurantDocument.DEFAULT_TENANT_ID, id);
    }

    Optional<RestaurantDocument> findById(String tenantId, String id);

    default SearchResult search(RestaurantSearchRequest request) {
        return search(RestaurantDocument.DEFAULT_TENANT_ID, request);
    }

    SearchResult search(String tenantId, RestaurantSearchRequest request);

    record SearchResult(List<RestaurantSearchItem> items, long total) {}
    record RestaurantSearchItem(RestaurantDocument restaurant, Double distanceMeters) {}
}
