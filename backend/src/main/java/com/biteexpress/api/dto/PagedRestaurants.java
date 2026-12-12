package com.biteexpress.api.dto;

import java.util.List;

public record PagedRestaurants(
        List<RestaurantResponse> results,
        int page,
        int limit,
        long total,
        boolean hasNext,
        Integer nextPage
) {
    public PagedRestaurants {
        results = results == null ? List.of() : List.copyOf(results);
    }

    public static PagedRestaurants of(List<RestaurantResponse> results, int page, int limit, long total) {
        boolean hasNext = hasNext(page, limit, total);
        return new PagedRestaurants(results, page, limit, total, hasNext, nextPage(page, hasNext));
    }

    static boolean hasNext(int page, int limit, long total) {
        return ((long) (page + 1) * limit) < total;
    }

    static Integer nextPage(int page, boolean hasNext) {
        return hasNext ? page + 1 : null;
    }
}
