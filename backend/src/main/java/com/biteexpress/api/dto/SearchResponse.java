package com.biteexpress.api.dto;

import java.util.List;

public record SearchResponse(
        String query,
        ParsedSearchCriteria parsed,
        List<RestaurantResponse> results,
        int page,
        int limit,
        long total,
        boolean hasNext,
        Integer nextPage
) {
    public SearchResponse {
        results = results == null ? List.of() : List.copyOf(results);
    }

    public static SearchResponse of(
            String query,
            ParsedSearchCriteria parsed,
            List<RestaurantResponse> results,
            int page,
            int limit,
            long total
    ) {
        boolean hasNext = PagedRestaurants.hasNext(page, limit, total);
        return new SearchResponse(
                query,
                parsed,
                results,
                page,
                limit,
                total,
                hasNext,
                PagedRestaurants.nextPage(page, hasNext)
        );
    }

    public record ParsedSearchCriteria(
            String city,
            String cuisine,
            Double minRating,
            Integer maxCostForTwo,
            String currency,
            String sort,
            String order
    ) {
        public ParsedSearchCriteria(
                String city,
                String cuisine,
                Double minRating,
                Integer maxCostForTwo,
                String sort,
                String order
        ) {
            this(city, cuisine, minRating, maxCostForTwo, null, sort, order);
        }
    }
}
