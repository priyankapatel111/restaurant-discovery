package com.biteexpress.api.model;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

@Document(collection = "countries")
public record CountryDocument(
        @Id Integer id,
        String name
) {}
