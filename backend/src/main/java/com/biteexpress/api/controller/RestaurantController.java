package com.biteexpress.api.controller;

import com.biteexpress.api.dto.CreateRestaurantRequest;
import com.biteexpress.api.dto.PagedRestaurants;
import com.biteexpress.api.dto.RestaurantDetailResponse;
import com.biteexpress.api.dto.RestaurantSearchRequest;
import com.biteexpress.api.dto.SearchResponse;
import com.biteexpress.api.service.RestaurantService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

@RestController
@RequestMapping("/v1/restaurants")
@Tag(name = "Restaurants", description = "BiteExpress restaurant discovery and onboarding APIs")
public class RestaurantController {
    private final RestaurantService service;

    public RestaurantController(RestaurantService service) {
        this.service = service;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Create a restaurant record")
    public ResponseEntity<RestaurantDetailResponse> create(@Valid @RequestBody CreateRestaurantRequest request) {
        RestaurantDetailResponse created = service.create(request);
        return ResponseEntity.created(URI.create("/v1/restaurants/" + created.id())).body(created);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get complete details for a single restaurant by ID")
    public RestaurantDetailResponse getById(@PathVariable String id) {
        return service.getById(id);
    }

    @GetMapping
    @Operation(summary = "List and filter/sort restaurants with optional geospatial distance")
    public PagedRestaurants search(@Valid @ParameterObject RestaurantSearchRequest request) {
        return service.search(request);
    }

    @GetMapping("/search")
    @Operation(summary = "Discover restaurants via natural-language query or structured filters")
    public SearchResponse naturalLanguageSearch(
            @RequestParam(required = false) String q,
            @Valid @ParameterObject RestaurantSearchRequest request) {
        return service.naturalLanguageSearch(q, request);
    }
}
