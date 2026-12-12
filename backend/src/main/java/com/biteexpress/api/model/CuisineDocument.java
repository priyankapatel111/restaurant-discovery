package com.biteexpress.api.model;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.util.List;

@Document(collection = "cuisines")
public record CuisineDocument(
        @Id String id,
        String name,
        List<String> aliases,
        long restaurantCount
) {}
