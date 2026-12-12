package com.biteexpress.api.service.impl;

import com.biteexpress.api.dto.CreateRestaurantRequest;
import com.biteexpress.api.dto.PagedRestaurants;
import com.biteexpress.api.dto.RestaurantDetailResponse;
import com.biteexpress.api.dto.RestaurantResponse;
import com.biteexpress.api.dto.RestaurantSearchRequest;
import com.biteexpress.api.dto.SearchResponse;
import com.biteexpress.api.exception.NotFoundException;
import com.biteexpress.api.mapper.RestaurantMapper;
import com.biteexpress.api.model.RestaurantDocument;
import com.biteexpress.api.repository.RestaurantRepository;
import com.biteexpress.api.service.NaturalLanguageSearchService;
import com.biteexpress.api.service.RestaurantService;
import com.biteexpress.api.tenant.TenantContextProvider;
import com.biteexpress.api.validation.RestaurantRequestValidator;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

@Service
public class RestaurantServiceImpl implements RestaurantService {
    private static final Logger log = LoggerFactory.getLogger(RestaurantServiceImpl.class);

    private final RestaurantRepository repository;
    private final NaturalLanguageSearchService naturalLanguageSearchService;
    private final TenantContextProvider tenantContextProvider;
    private final RestaurantRequestValidator validator;
    private final RestaurantMapper mapper;
    private final Counter cuisineCatalogFailureCounter;

    @Autowired
    public RestaurantServiceImpl(
            RestaurantRepository repository,
            NaturalLanguageSearchService naturalLanguageSearchService,
            TenantContextProvider tenantContextProvider,
            RestaurantRequestValidator validator,
            RestaurantMapper mapper,
            ObjectProvider<MeterRegistry> meterRegistryProvider) {
        this(
                repository,
                naturalLanguageSearchService,
                tenantContextProvider,
                validator,
                mapper,
                meterRegistryProvider == null ? null : meterRegistryProvider.getIfAvailable()
        );
    }

    public RestaurantServiceImpl(
            RestaurantRepository repository,
            NaturalLanguageSearchService naturalLanguageSearchService,
            TenantContextProvider tenantContextProvider,
            RestaurantRequestValidator validator,
            RestaurantMapper mapper,
            MeterRegistry meterRegistry) {
        this.repository = repository;
        this.naturalLanguageSearchService = naturalLanguageSearchService;
        this.tenantContextProvider = tenantContextProvider;
        this.validator = validator;
        this.mapper = mapper;
        this.cuisineCatalogFailureCounter = meterRegistry == null
                ? null
                : Counter.builder("biteexpress.cuisine.catalog.update.failures")
                        .description("Number of non-fatal cuisine catalog counter update failures during restaurant creation")
                        .register(meterRegistry);
    }

    @Override
    public RestaurantDetailResponse create(CreateRestaurantRequest request) {
        String tenantId = tenantContextProvider.currentTenantId();
        String id = UUID.randomUUID().toString();
        RestaurantDocument.GeoPoint location = validator.validateAndBuildLocation(
                request.latitude(), request.longitude(), request.countryCode());
        RestaurantDocument restaurant = mapper.toNewDocument(id, tenantId, request, location);

        RestaurantDocument saved = repository.save(restaurant);
        try {
            repository.incrementCuisineCatalog(saved.cuisines());
        } catch (RuntimeException ex) {
            log.error("Failed to update cuisine catalog counts after saving restaurantId={}; "
                    + "run reconcileCuisineCatalog to repair derived counts", saved.id(), ex);
            if (cuisineCatalogFailureCounter != null) {
                cuisineCatalogFailureCounter.increment();
            }
        }
        return mapper.toDetail(saved);
    }

    @Override
    public void reconcileCuisineCatalog() {
        repository.reconcileCuisineCatalog();
    }

    @Override
    public RestaurantDetailResponse getById(String id) {
        return repository.findById(tenantContextProvider.currentTenantId(), id)
                .map(mapper::toDetail)
                .orElseThrow(() -> new NotFoundException("Restaurant not found: " + id));
    }

    @Override
    public PagedRestaurants search(RestaurantSearchRequest request) {
        validator.validateSearch(request);
        var result = repository.search(tenantContextProvider.currentTenantId(), request);
        List<RestaurantResponse> responses = result.items().stream()
                .map(item -> mapper.toResponse(item.restaurant(), item.distanceMeters()))
                .toList();
        return PagedRestaurants.of(responses, request.pageOrDefault(), request.limitOrDefault(), result.total());
    }

    @Override
    public SearchResponse naturalLanguageSearch(String query, RestaurantSearchRequest explicit) {
        if (query == null) {
            var result = search(explicit);
            return SearchResponse.of(
                    null,
                    new SearchResponse.ParsedSearchCriteria(
                            explicit.city(), explicit.cuisine(), explicit.minRating(),
                            explicit.maxCostForTwo(), explicit.currency(), explicit.sort(), explicit.order()),
                    result.results(), result.page(), result.limit(), result.total()
            );
        }
        if (query.isBlank()) {
            throw new IllegalArgumentException("Query parameter 'q' must not be blank when provided");
        }

        var parsed = naturalLanguageSearchService.parse(query);
        String resolvedCuisine = explicit.cuisine();
        String resolvedKeyword = hasText(explicit.keyword())
                ? explicit.keyword()
                : (!hasText(explicit.cuisine()) ? parsed.cuisine() : null);

        String resolvedSort = hasText(explicit.sort()) ? explicit.sort() : parsed.sort();
        String resolvedOrder = hasText(explicit.order()) ? explicit.order() : parsed.order();
        String resolvedCurrency = hasText(explicit.currency()) ? explicit.currency() : parsed.currency();

        RestaurantSearchRequest merged = new RestaurantSearchRequest(
                explicit.name(),
                hasText(explicit.city()) ? explicit.city() : parsed.city(),
                resolvedCuisine,
                resolvedKeyword,
                explicit.minRating() != null ? explicit.minRating() : parsed.minRating(),
                explicit.maxCostForTwo() != null ? explicit.maxCostForTwo() : parsed.maxCostForTwo(),
                resolvedCurrency,
                explicit.latitude(),
                explicit.longitude(),
                explicit.maxDistanceKm(),
                resolvedSort,
                resolvedOrder,
                explicit.page(),
                explicit.limit()
        );

        var result = search(merged);
        String reportedCuisine = hasText(explicit.cuisine()) ? explicit.cuisine() : parsed.cuisine();
        return SearchResponse.of(
                query,
                new SearchResponse.ParsedSearchCriteria(
                        merged.city(), reportedCuisine, merged.minRating(),
                        merged.maxCostForTwo(), merged.currency(), merged.sort(), merged.order()),
                result.results(), result.page(), result.limit(), result.total()
        );
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
