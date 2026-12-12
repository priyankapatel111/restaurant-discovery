package com.biteexpress.api.service;

public interface NaturalLanguageSearchService {
    ParsedQuery parse(String raw);

    record ParsedQuery(
            String city,
            String cuisine,
            Double minRating,
            Integer maxCostForTwo,
            String currency,
            String sort,
            String order
    ) {
        public ParsedQuery(String city, String cuisine, Double minRating,
                           Integer maxCostForTwo, String sort, String order) {
            this(city, cuisine, minRating, maxCostForTwo, null, sort, order);
        }
    }
}
