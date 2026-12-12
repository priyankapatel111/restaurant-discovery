package com.biteexpress.api.service;

import com.biteexpress.api.dto.CreateRestaurantRequest;
import com.biteexpress.api.dto.PagedRestaurants;
import com.biteexpress.api.dto.RestaurantDetailResponse;
import com.biteexpress.api.dto.RestaurantSearchRequest;
import com.biteexpress.api.dto.SearchResponse;

public interface RestaurantService {
    RestaurantDetailResponse create(CreateRestaurantRequest request);

    void reconcileCuisineCatalog();

    RestaurantDetailResponse getById(String id);

    PagedRestaurants search(RestaurantSearchRequest request);

    SearchResponse naturalLanguageSearch(String query, RestaurantSearchRequest explicit);
}
