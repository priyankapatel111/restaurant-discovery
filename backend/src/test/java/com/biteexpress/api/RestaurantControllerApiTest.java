package com.biteexpress.api;

import com.biteexpress.api.dto.PagedRestaurants;
import com.biteexpress.api.dto.RestaurantDetailResponse;
import com.biteexpress.api.dto.SearchResponse;
import com.biteexpress.api.exception.NotFoundException;
import com.biteexpress.api.service.RestaurantService;
import com.mongodb.MongoExecutionTimeoutException;
import org.bson.BsonDocument;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest
class RestaurantControllerApiTest {
    @Autowired MockMvc mvc;
    @MockitoBean RestaurantService service;

    @Test
    void getRestaurantByIdReturnsExpectedShape() throws Exception {
        when(service.getById("123")).thenReturn(new RestaurantDetailResponse(
                "123", "Demo Restaurant", "1 Main St", "Gurgaon", null, null,
                "India", 1, 28.45, 77.02, List.of("North Indian"), 800, "INR", 2,
                false, true, true, false, 4.3, 100, "Green", "Very Good"));

        mvc.perform(get("/v1/restaurants/123").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("123"))
                .andExpect(jsonPath("$.name").value("Demo Restaurant"))
                .andExpect(jsonPath("$.averageRating").value(4.3));
    }

    @Test
    void getMissingRestaurantReturnsNotFound() throws Exception {
        when(service.getById("missing")).thenThrow(new NotFoundException("Restaurant not found: missing"));

        mvc.perform(get("/v1/restaurants/missing").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.message").value("Restaurant not found: missing"));
    }

    @Test
    void createEndpointReturnsCreated() throws Exception {
        when(service.create(any())).thenReturn(new RestaurantDetailResponse(
                "new-id", "Demo Restaurant", "1 Main St", "Gurgaon", null, null,
                "India", 1, 28.45, 77.02, List.of("South Indian"), 700, "INR", 2,
                false, true, true, false, 4.4, 100, "Green", "Very Good"));

        mvc.perform(post("/v1/restaurants")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Demo Restaurant\",\"address\":\"1 Main St\",\"city\":\"Gurgaon\",\"country\":\"India\",\"countryCode\":1,\"latitude\":28.45,\"longitude\":77.02,\"cuisines\":[\"South Indian\"],\"averageCostForTwo\":700,\"currency\":\"INR\",\"priceRange\":2,\"averageRating\":4.4,\"votes\":100}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/v1/restaurants/new-id"))
                .andExpect(jsonPath("$.id").value("new-id"));
    }

    @Test
    void createEndpointRejectsInvalidPayloadAndZeroCost() throws Exception {
        mvc.perform(post("/v1/restaurants")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"\",\"address\":\"\",\"city\":\"Gurgaon\",\"country\":\"India\",\"averageCostForTwo\":0,\"averageRating\":7.5}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.fieldErrors.name").exists())
                .andExpect(jsonPath("$.fieldErrors.averageCostForTwo").exists())
                .andExpect(jsonPath("$.fieldErrors.averageRating").exists());
    }

    @Test
    void searchEndpointWorksWithoutQueryParam() throws Exception {
        when(service.naturalLanguageSearch(eq(null), any()))
                .thenReturn(SearchResponse.of(
                        null,
                        new SearchResponse.ParsedSearchCriteria(
                                "Gurgaon", "North Indian", null, null, null, "rating", "desc"),
                        List.of(), 0, 20, 10));

        mvc.perform(get("/v1/restaurants/search")
                        .param("city", "Gurgaon")
                        .param("cuisine", "North Indian"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.parsed.city").value("Gurgaon"))
                .andExpect(jsonPath("$.total").value(10));
    }

    @Test
    void unexpectedExceptionReturnsStructured500WithoutLeakingDetails() throws Exception {
        when(service.getById("boom")).thenThrow(new RuntimeException("sensitive internal stack info"));

        mvc.perform(get("/v1/restaurants/boom").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.status").value(500))
                .andExpect(jsonPath("$.message").value("An unexpected error occurred. Please try again later."));
    }

    @Test
    void naturalLanguageEndpointReturnsParsedQueryAndPaginationMetadata() throws Exception {
        when(service.naturalLanguageSearch(any(), any()))
                .thenReturn(SearchResponse.of(
                        "Best restaurants in Gurgaon with South Indian Food",
                        new SearchResponse.ParsedSearchCriteria(
                                "Gurgaon", "South Indian", null, null, null, "rating", "desc"),
                        List.of(), 0, 20, 45));

        mvc.perform(get("/v1/restaurants/search")
                        .param("q", "Best restaurants in Gurgaon with South Indian Food"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.parsed.city").value("Gurgaon"))
                .andExpect(jsonPath("$.parsed.cuisine").value("South Indian"))
                .andExpect(jsonPath("$.hasNext").value(true))
                .andExpect(jsonPath("$.nextPage").value(1));
    }

    @Test
    void listEndpointReturnsPagedEnvelope() throws Exception {
        when(service.search(any())).thenReturn(PagedRestaurants.of(
                List.of(), 0, 20, 0));

        mvc.perform(get("/v1/restaurants").param("city", "Gurgaon"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.limit").value(20))
                .andExpect(jsonPath("$.total").value(0))
                .andExpect(jsonPath("$.hasNext").value(false));
    }

    @Test
    void listEndpointRejectsTypeMismatchQueryParam() throws Exception {
        mvc.perform(get("/v1/restaurants").param("minRating", "not-a-number"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
    }

    @Test
    void listEndpointRejectsOutOfRangeDecimalRatingAndCoordinates() throws Exception {
        mvc.perform(get("/v1/restaurants").param("minRating", "-0.1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.minRating").exists());

        mvc.perform(get("/v1/restaurants").param("minRating", "5.1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.minRating").exists());

        mvc.perform(get("/v1/restaurants").param("latitude", "90.1").param("longitude", "77.0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.latitude").exists());

        mvc.perform(get("/v1/restaurants").param("latitude", "-90.1").param("longitude", "77.0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.latitude").exists());

        mvc.perform(get("/v1/restaurants").param("latitude", "28.45").param("longitude", "180.1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.longitude").exists());

        mvc.perform(get("/v1/restaurants").param("latitude", "28.45").param("longitude", "-180.1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.longitude").exists());
    }

    @Test
    void listEndpointRejectsInvalidDistanceAndPaginationBoundaries() throws Exception {
        mvc.perform(get("/v1/restaurants")
                        .param("latitude", "28.45")
                        .param("longitude", "77.02")
                        .param("maxDistanceKm", "-0.5"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.maxDistanceKm").exists());

        mvc.perform(get("/v1/restaurants").param("page", "-1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.page").exists());

        mvc.perform(get("/v1/restaurants").param("page", "1001"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.page").exists());

        mvc.perform(get("/v1/restaurants").param("limit", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.limit").exists());

        mvc.perform(get("/v1/restaurants").param("limit", "101"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.limit").exists());
    }

    @Test
    void mapsServiceValidationAndDatabaseFailuresAndMethodErrorsCorrectly() throws Exception {
        doThrow(new IllegalArgumentException("Unsupported sort field: bogus"))
                .when(service).search(any());
        mvc.perform(get("/v1/restaurants").param("sort", "bogus"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("Unsupported sort field: bogus"));

        doThrow(new MongoExecutionTimeoutException(50, "Timed out", new BsonDocument()))
                .when(service).search(any());
        mvc.perform(get("/v1/restaurants").param("city", "Gurgaon"))
                .andExpect(status().isGatewayTimeout())
                .andExpect(jsonPath("$.status").value(504));

        doThrow(new DataAccessResourceFailureException("Mongo unavailable"))
                .when(service).getById("db-down");
        mvc.perform(get("/v1/restaurants/db-down"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value(503));

        mvc.perform(post("/v1/restaurants")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{invalid json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Malformed JSON request body"));

        mvc.perform(delete("/v1/restaurants/123"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.status").value(405));
    }
}
