package com.biteexpress.api.ingestion;

import com.biteexpress.api.model.RestaurantDocument;

import java.util.Map;
import java.util.function.Consumer;

public interface RestaurantDatasetReader {
    Map<Integer, String> countryNames();

    long readRestaurants(String tenantId, Consumer<RestaurantDocument> consumer) throws Exception;
}
