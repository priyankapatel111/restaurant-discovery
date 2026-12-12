package com.biteexpress.api;

import com.biteexpress.api.dto.CreateRestaurantRequest;
import com.biteexpress.api.dto.PagedRestaurants;
import com.biteexpress.api.dto.RestaurantDetailResponse;
import com.biteexpress.api.dto.RestaurantSearchRequest;
import com.biteexpress.api.dto.SearchResponse;
import com.biteexpress.api.exception.NotFoundException;
import com.biteexpress.api.mapper.impl.RestaurantMapperImpl;
import com.biteexpress.api.model.RestaurantDocument;
import com.biteexpress.api.repository.RestaurantRepository;
import com.biteexpress.api.service.NaturalLanguageSearchService;
import com.biteexpress.api.service.RestaurantService;
import com.biteexpress.api.service.impl.RestaurantServiceImpl;
import com.biteexpress.api.tenant.TenantContextProvider;
import com.biteexpress.api.validation.impl.RestaurantRequestValidatorImpl;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class RestaurantServiceTest {
    private RestaurantRepository repository;
    private NaturalLanguageSearchService nlSearchService;
    private TenantContextProvider tenantContextProvider;
    private SimpleMeterRegistry meterRegistry;
    private RestaurantService service;

    @BeforeEach
    void setUp() {
        repository = mock(RestaurantRepository.class);
        nlSearchService = mock(NaturalLanguageSearchService.class);
        tenantContextProvider = () -> "biteexpress";
        meterRegistry = new SimpleMeterRegistry();
        service = new RestaurantServiceImpl(
                repository,
                nlSearchService,
                tenantContextProvider,
                new RestaurantRequestValidatorImpl(),
                new RestaurantMapperImpl(),
                meterRegistry
        );
    }

    @Test
    void createSucceedsAndRecordsMetricWhenCuisineCatalogUpdateFails() {
        when(repository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        doThrow(new RuntimeException("Simulated transient cuisine catalog error"))
                .when(repository).incrementCuisineCatalog(any());

        RestaurantDetailResponse response = service.create(sampleCreateRequest(28.4595, 77.0266, "INR"));

        assertThat(response.name()).isEqualTo("Resilient Kitchen");
        assertThat(response.currency()).isEqualTo("Indian Rupees(Rs.)");
        assertThat(meterRegistry.counter("biteexpress.cuisine.catalog.update.failures").count())
                .isEqualTo(1.0);
    }

    @Test
    void createRejectsInvalidCoordinatesBeforeSaving() {
        assertThatThrownBy(() -> service.create(sampleCreateRequest(0.0, 77.0266, "INR")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("0.0");

        verifyNoInteractions(repository);
    }

    @Test
    void getByIdReturnsMappedDetailAndThrowsNotFoundWhenMissing() {
        RestaurantDocument doc = RestaurantDocument.create(
                "r-1", "Dakshin Kitchen", "Cyber Hub", "Gurgaon", "DLF", "DLF, Gurgaon",
                "India", 1, new RestaurantDocument.GeoPoint("Point", List.of(77.08, 28.49)),
                List.of(new RestaurantDocument.CuisineRef("south-indian", "South Indian")),
                new RestaurantDocument.Pricing(900, "Indian Rupees(Rs.)", 2),
                new RestaurantDocument.Operations(true, true, false, false),
                new RestaurantDocument.Rating(4.5, 200, "Green", "Very Good")
        );
        when(repository.findById("biteexpress", "r-1")).thenReturn(Optional.of(doc));
        when(repository.findById("biteexpress", "missing")).thenReturn(Optional.empty());

        RestaurantDetailResponse detail = service.getById("r-1");
        assertThat(detail.id()).isEqualTo("r-1");
        assertThat(detail.latitude()).isEqualTo(28.49);
        assertThat(detail.longitude()).isEqualTo(77.08);
        assertThat(detail.cuisines()).containsExactly("South Indian");

        assertThatThrownBy(() -> service.getById("missing"))
                .isInstanceOf(NotFoundException.class)
                .hasMessageContaining("missing");
    }

    @Test
    void searchConvertsDistanceMetersToKilometersAndPaginates() {
        RestaurantDocument doc = RestaurantDocument.create(
                "r-2", "Cafe", "MG Road", "Gurgaon", null, null,
                "India", 1, null, List.of(), null, null,
                new RestaurantDocument.Rating(4.1, 30, "Green", "Good")
        );
        var request = new RestaurantSearchRequest(
                null, "Gurgaon", null, null, null, null, null,
                28.45, 77.02, 5.0, "distance", "asc", 0, 1);
        when(repository.search("biteexpress", request)).thenReturn(new RestaurantRepository.SearchResult(
                List.of(new RestaurantRepository.RestaurantSearchItem(doc, 1500.0)), 3L));

        PagedRestaurants paged = service.search(request);
        assertThat(paged.results()).hasSize(1);
        assertThat(paged.results().getFirst().distanceKm()).isEqualTo(1.5);
        assertThat(paged.hasNext()).isTrue();
        assertThat(paged.nextPage()).isEqualTo(1);
    }

    @Test
    void naturalLanguageSearchHandlesNullBlankAndExplicitOverrides() {
        var explicitOnly = new RestaurantSearchRequest(
                null, "Gurgaon", "North Indian", null, null, null, null,
                null, null, null, "rating", "desc", 0, 20);
        when(repository.search("biteexpress", explicitOnly))
                .thenReturn(new RestaurantRepository.SearchResult(List.of(), 0L));

        SearchResponse noQuery = service.naturalLanguageSearch(null, explicitOnly);
        assertThat(noQuery.query()).isNull();
        assertThat(noQuery.parsed().city()).isEqualTo("Gurgaon");
        verifyNoInteractions(nlSearchService);

        assertThatThrownBy(() -> service.naturalLanguageSearch("   ", explicitOnly))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("must not be blank");

        when(nlSearchService.parse("Cheap South Indian food in Gurgaon under Rs 1000"))
                .thenReturn(new NaturalLanguageSearchService.ParsedQuery(
                        "Gurgaon", "South Indian", 4.0, 1000, "Indian Rupees(Rs.)", "cost", "asc"));
        var overrideExplicit = new RestaurantSearchRequest(
                null, "New Delhi", null, null, 4.5, null, null,
                null, null, null, null, null, 0, 10);
        when(repository.search(eq("biteexpress"), any()))
                .thenReturn(new RestaurantRepository.SearchResult(List.of(), 0L));

        SearchResponse merged = service.naturalLanguageSearch(
                "Cheap South Indian food in Gurgaon under Rs 1000", overrideExplicit);
        assertThat(merged.parsed().city()).isEqualTo("New Delhi");
        assertThat(merged.parsed().minRating()).isEqualTo(4.5);
        assertThat(merged.parsed().maxCostForTwo()).isEqualTo(1000);
        assertThat(merged.parsed().currency()).isEqualTo("Indian Rupees(Rs.)");
        assertThat(merged.parsed().cuisine()).isEqualTo("South Indian");
        assertThat(merged.parsed().sort()).isEqualTo("cost");
    }

    @Test
    void reconcileCuisineCatalogDelegatesToRepository() {
        service.reconcileCuisineCatalog();
        verify(repository).reconcileCuisineCatalog();
    }

    private CreateRestaurantRequest sampleCreateRequest(Double lat, Double lon, String currency) {
        return new CreateRestaurantRequest(
                "Resilient Kitchen",
                "10 MG Road",
                "Gurgaon",
                null,
                null,
                "India",
                1,
                lat,
                lon,
                List.of("North Indian"),
                900,
                currency,
                2,
                false,
                true,
                true,
                false,
                4.3,
                40,
                "Green",
                "Very Good"
        );
    }
}
