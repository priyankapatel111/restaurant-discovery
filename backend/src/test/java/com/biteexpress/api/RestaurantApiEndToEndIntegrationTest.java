package com.biteexpress.api;

import com.biteexpress.api.model.RestaurantDocument;
import com.biteexpress.api.repository.RestaurantRepository;
import com.biteexpress.api.util.RestaurantTextNormalizer;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.nullValue;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "app.data-import.enabled=false")
@AutoConfigureMockMvc
@AutoConfigureObservability
class RestaurantApiEndToEndIntegrationTest extends AbstractMongoIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired RestaurantRepository repository;
    @Autowired MongoTemplate mongoTemplate;

    @BeforeEach
    void seed() {
        mongoTemplate.getCollection("restaurants").deleteMany(new Document());
        mongoTemplate.getCollection("cuisines").deleteMany(new Document());

        repository.save(RestaurantDocument.create(
                "101", "Dakshin Kitchen", "Cyber Hub", "Gurgaon", "DLF Cyber City", "DLF Cyber City, Gurgaon",
                "India", 1,
                new RestaurantDocument.GeoPoint("Point", List.of(77.0889, 28.4950)),
                RestaurantTextNormalizer.parseCuisineList(List.of("South Indian")),
                new RestaurantDocument.Pricing(900, "Indian Rupees(Rs.)", 2),
                new RestaurantDocument.Operations(true, true, true, false),
                new RestaurantDocument.Rating(4.5, 420, "Green", "Very Good")
        ));

        repository.save(RestaurantDocument.create(
                "102", "Budget Dosa Corner", "MG Road", "Gurgaon", "MG Road", "MG Road, Gurgaon",
                "India", 1,
                new RestaurantDocument.GeoPoint("Point", List.of(77.0720, 28.4800)),
                RestaurantTextNormalizer.parseCuisineList(List.of("South Indian", "Street Food")),
                new RestaurantDocument.Pricing(500, "Indian Rupees(Rs.)", 1),
                new RestaurantDocument.Operations(false, true, true, false),
                new RestaurantDocument.Rating(4.0, 150, "Green", "Good")
        ));

        repository.save(RestaurantDocument.create(
                "103", "Goli Vada Pav No. 1", "Sector 14", "Gurgaon", "Sector 14", "Sector 14, Gurgaon",
                "India", 1,
                new RestaurantDocument.GeoPoint("Point", List.of(77.0410, 28.4720)),
                RestaurantTextNormalizer.parseCuisineList(List.of("Street Food")),
                new RestaurantDocument.Pricing(200, "Indian Rupees(Rs.)", 1),
                new RestaurantDocument.Operations(false, true, true, false),
                new RestaurantDocument.Rating(4.2, 210, "Green", "Very Good")
        ));

        repository.save(RestaurantDocument.create(
                "104", "Connaught Bistro", "Connaught Place", "New Delhi", "CP", "CP, New Delhi",
                "India", 1,
                new RestaurantDocument.GeoPoint("Point", List.of(77.2197, 28.6328)),
                RestaurantTextNormalizer.parseCuisineList(List.of("Continental", "Italian")),
                new RestaurantDocument.Pricing(1600, "Indian Rupees(Rs.)", 3),
                new RestaurantDocument.Operations(true, false, false, false),
                new RestaurantDocument.Rating(4.7, 890, "Dark Green", "Excellent")
        ));
    }

    @Test
    void postAndGetByIdRoundTripPersistsWithServerDefaultTenant() throws Exception {
        String payload = """
                {
                  "name": "BiteExpress Flagship",
                  "address": "12 Golf Course Rd",
                  "city": "Gurgaon",
                  "country": "India",
                  "countryCode": 1,
                  "latitude": 28.4500,
                  "longitude": 77.0900,
                  "cuisines": ["Mughlai", "North Indian"],
                  "averageCostForTwo": 1200,
                  "currency": "Indian Rupees(Rs.)",
                  "priceRange": 3,
                  "onlineDelivery": true,
                  "deliveringNow": true,
                  "averageRating": 4.4,
                  "votes": 50
                }
                """;

        String responseBody = mvc.perform(post("/v1/restaurants")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", startsWith("/v1/restaurants/")))
                .andExpect(jsonPath("$.name").value("BiteExpress Flagship"))
                .andReturn().getResponse().getContentAsString();

        String createdId = new Document(Document.parse(responseBody)).getString("id");
        mvc.perform(get("/v1/restaurants/" + createdId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(createdId))
                .andExpect(jsonPath("$.city").value("Gurgaon"));

        Document stored = mongoTemplate.getCollection("restaurants")
                .find(new Document("_id", createdId)).first();
        assertThat(stored).isNotNull();
        assertThat(stored.getString("tenantId")).isEqualTo("biteexpress");
        assertThat(((Number) stored.get("schemaVersion")).intValue()).isEqualTo(1);

        Document cuisineDoc = mongoTemplate.getCollection("cuisines")
                .find(new Document("_id", "mughlai")).first();
        assertThat(cuisineDoc).isNotNull();
        assertThat(((Number) cuisineDoc.get("restaurantCount")).longValue()).isEqualTo(1L);
    }

    @Test
    void naturalLanguageAssessmentExamplesAndStructuredParityWorkEndToEnd() throws Exception {
        mvc.perform(get("/v1/restaurants/search")
                        .param("q", "Best restaurants in Gurgaon with South Indian Food"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.results[0].name").value("Dakshin Kitchen"));

        mvc.perform(get("/v1/restaurants/search")
                        .param("q", "Restaurants in Gurgaon under Rs. 1000 for two"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(3))
                .andExpect(jsonPath("$.parsed.maxCostForTwo").value(1000))
                .andExpect(jsonPath("$.parsed.currency").value("Indian Rupees(Rs.)"));

        mvc.perform(get("/v1/restaurants/search")
                        .param("q", "Nearest place that serves Vada Pav")
                        .param("latitude", "28.4700")
                        .param("longitude", "77.0400"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.results[0].name").value("Goli Vada Pav No. 1"))
                .andExpect(jsonPath("$.results[0].distanceKm").isNumber());

        // Full parity check: /v1/restaurants/search without q supports all structured filters/sorts
        mvc.perform(get("/v1/restaurants/search")
                        .param("name", "Dakshin")
                        .param("city", "Gurgaon")
                        .param("cuisine", "South Indian")
                        .param("minRating", "4.0")
                        .param("latitude", "28.4950")
                        .param("longitude", "77.0889")
                        .param("maxDistanceKm", "2.0")
                        .param("sort", "name")
                        .param("order", "asc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.results[0].id").value("101"));
    }

    @Test
    void supportsPaginationMetadataForLoadMoreAcrossListingAndSearch() throws Exception {
        mvc.perform(get("/v1/restaurants")
                        .param("city", "Gurgaon")
                        .param("page", "0")
                        .param("limit", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(3))
                .andExpect(jsonPath("$.results.length()").value(2))
                .andExpect(jsonPath("$.hasNext").value(true))
                .andExpect(jsonPath("$.nextPage").value(1));

        mvc.perform(get("/v1/restaurants")
                        .param("city", "Gurgaon")
                        .param("page", "1")
                        .param("limit", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(3))
                .andExpect(jsonPath("$.results.length()").value(1))
                .andExpect(jsonPath("$.hasNext").value(false))
                .andExpect(jsonPath("$.nextPage").value(nullValue()));

        mvc.perform(get("/v1/restaurants/search")
                        .param("q", "Restaurants in Gurgaon under Rs. 1000 for two")
                        .param("page", "0")
                        .param("limit", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hasNext").value(true))
                .andExpect(jsonPath("$.nextPage").value(1));

        mvc.perform(get("/v1/restaurants/search")
                        .param("q", "Restaurants in Gurgaon under Rs. 1000 for two")
                        .param("page", "1")
                        .param("limit", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hasNext").value(false))
                .andExpect(jsonPath("$.nextPage").value(nullValue()));
    }

    @Test
    void enforcesValidationSupportsSortsAndExposesPrometheusMetrics() throws Exception {
        mvc.perform(get("/v1/restaurants/search")
                        .param("q", "Nearest place that serves Vada Pav"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        mvc.perform(get("/v1/restaurants/search").param("q", "   "))
                .andExpect(status().isBadRequest());

        mvc.perform(get("/v1/restaurants").param("latitude", "28.45"))
                .andExpect(status().isBadRequest());

        mvc.perform(get("/v1/restaurants/does-not-exist"))
                .andExpect(status().isNotFound());

        mvc.perform(get("/v1/restaurants")
                        .param("sort", "city")
                        .param("order", "asc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results[0].city").value("Gurgaon"))
                .andExpect(jsonPath("$.results[3].city").value("New Delhi"));

        mvc.perform(get("/v1/restaurants")
                        .param("sort", "cuisines")
                        .param("order", "asc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results[0].cuisines[0]").value("Continental"));

        mvc.perform(get("/actuator/prometheus"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("jvm_memory_used_bytes")));
    }

    @Test
    void enforcesCurrencyNormalizationMismatchAndEmptyResultsAndNegativeValidation() throws Exception {
        String inrPayload = """
                {
                  "name": "Alias Currency Bistro",
                  "address": "99 Cyber Park",
                  "city": "Gurgaon",
                  "country": "India",
                  "countryCode": 1,
                  "latitude": 28.4600,
                  "longitude": 77.0300,
                  "cuisines": ["North Indian"],
                  "averageCostForTwo": 950,
                  "currency": "INR",
                  "priceRange": 2,
                  "averageRating": 4.2,
                  "votes": 25
                }
                """;

        mvc.perform(post("/v1/restaurants")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(inrPayload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.currency").value("Indian Rupees(Rs.)"));

        // Newly created restaurant with "INR" alias must be discoverable via currency=INR and NL INR search
        mvc.perform(get("/v1/restaurants")
                        .param("name", "Alias Currency Bistro")
                        .param("maxCostForTwo", "1000")
                        .param("currency", "INR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1));

        // Currency mismatch excludes INR records cleanly with empty results
        mvc.perform(get("/v1/restaurants")
                        .param("name", "Alias Currency Bistro")
                        .param("maxCostForTwo", "1000")
                        .param("currency", "USD"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(0))
                .andExpect(jsonPath("$.results.length()").value(0))
                .andExpect(jsonPath("$.hasNext").value(false))
                .andExpect(jsonPath("$.nextPage").value(nullValue()));

        // Omitting currency when filtering or sorting by cost must fail with 400
        mvc.perform(get("/v1/restaurants").param("maxCostForTwo", "1000"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/v1/restaurants").param("sort", "cost").param("order", "asc"))
                .andExpect(status().isBadRequest());

        // Negative validation boundary checks end-to-end
        mvc.perform(get("/v1/restaurants").param("minRating", "-0.1"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/v1/restaurants").param("minRating", "5.1"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/v1/restaurants").param("longitude", "77.02"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/v1/restaurants").param("maxDistanceKm", "-1"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/v1/restaurants").param("maxDistanceKm", "5"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/v1/restaurants").param("sort", "unknown"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/v1/restaurants").param("order", "sideways"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/v1/restaurants").param("page", "-1"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/v1/restaurants").param("limit", "101"))
                .andExpect(status().isBadRequest());

        // Geospatial POST rules: reject single-zero and India out-of-country coordinates
        mvc.perform(post("/v1/restaurants")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Zero Lat","address":"1 Rd","city":"Gurgaon","country":"India","countryCode":1,"latitude":0.0,"longitude":77.0}
                                """))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/v1/restaurants")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Out Of India","address":"1 Rd","city":"Gurgaon","country":"India","countryCode":1,"latitude":34.0,"longitude":35.0}
                                """))
                .andExpect(status().isBadRequest());
    }
}
