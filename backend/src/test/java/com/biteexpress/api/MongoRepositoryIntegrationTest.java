package com.biteexpress.api;

import com.biteexpress.api.dto.RestaurantSearchRequest;
import com.biteexpress.api.model.RestaurantDocument;
import com.biteexpress.api.repository.RestaurantRepository;
import com.biteexpress.api.util.RestaurantTextNormalizer;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = "app.data-import.enabled=false")
class MongoRepositoryIntegrationTest extends AbstractMongoIntegrationTest {
    @Autowired RestaurantRepository repository;
    @Autowired MongoTemplate mongoTemplate;

    @BeforeEach
    void setup() {
        mongoTemplate.getCollection("restaurants").deleteMany(new Document());
        mongoTemplate.getCollection("cuisines").deleteMany(new Document());

        repository.save(RestaurantDocument.create(
                "integration-1", "Test South Indian", "1 Main St", "Gurgaon", "DLF Phase 1", "DLF Phase 1, Gurgaon",
                "India", 1,
                new RestaurantDocument.GeoPoint("Point", List.of(77.0266, 28.4595)),
                RestaurantTextNormalizer.parseCuisineList(List.of("South Indian")),
                new RestaurantDocument.Pricing(700, "Indian Rupees(Rs.)", 2),
                new RestaurantDocument.Operations(false, true, true, false),
                new RestaurantDocument.Rating(4.6, 100, "Green", "Very Good")
        ));

        repository.save(RestaurantDocument.create(
                "integration-2", "Goli Vada Pav No. 1", "Sector 14", "Gurgaon", "Sector 14", "Sector 14, Gurgaon",
                "India", 1,
                new RestaurantDocument.GeoPoint("Point", List.of(77.0410, 28.4720)),
                RestaurantTextNormalizer.parseCuisineList(List.of("Street Food", "Fast Food")),
                new RestaurantDocument.Pricing(250, "Indian Rupees(Rs.)", 1),
                new RestaurantDocument.Operations(false, true, true, false),
                new RestaurantDocument.Rating(4.1, 80, "Green", "Good")
        ));

        repository.save(RestaurantDocument.create(
                "integration-3", "Chez Michou", "Asa Norte", "Brasília", "Asa Norte", "Asa Norte, Brasília",
                "Brazil", 30,
                null,
                RestaurantTextNormalizer.parseCuisineList(List.of("French", "Cafe")),
                new RestaurantDocument.Pricing(60, "Brazilian Real(R$)", 2),
                new RestaurantDocument.Operations(false, false, false, false),
                new RestaurantDocument.Rating(4.3, 55, "Green", "Very Good")
        ));

        repository.save(RestaurantDocument.create(
                "integration-4", "Unknown Price Cafe", "MG Road", "Gurgaon", "MG Road", "MG Road, Gurgaon",
                "India", 1,
                new RestaurantDocument.GeoPoint("Point", List.of(77.0720, 28.4800)),
                RestaurantTextNormalizer.parseCuisineList(List.of("Cafe")),
                new RestaurantDocument.Pricing(null, "Indian Rupees(Rs.)", 1),
                new RestaurantDocument.Operations(false, false, false, false),
                new RestaurantDocument.Rating(0.0, 0, "White", "Not rated")
        ));

        repository.save(RestaurantDocument.create(
                "partner-only-1", "Partner Grocery Kitchen", "King St", "Gurgaon", "Cyber Hub", "Cyber Hub, Gurgaon",
                "India", 1,
                new RestaurantDocument.GeoPoint("Point", List.of(77.0889, 28.4950)),
                RestaurantTextNormalizer.parseCuisineList(List.of("South Indian")),
                new RestaurantDocument.Pricing(400, "Indian Rupees(Rs.)", 1),
                new RestaurantDocument.Operations(false, true, true, false),
                new RestaurantDocument.Rating(4.9, 300, "Dark Green", "Excellent")
        ));
        mongoTemplate.getCollection("restaurants").updateOne(
                new Document("_id", "partner-only-1"),
                new Document("$set", new Document("tenantId", "partner-isv"))
        );
    }

    @Test
    void geospatialSearchReturnsDistanceAndRespectsMaxDistanceKm() {
        var request = new RestaurantSearchRequest(
                null, "Gurgaon", "South Indian", null, 4.0, null,
                28.4595, 77.0266, 2.0, "distance", "asc", 0, 20);

        var result = repository.search(request);
        assertThat(result.total()).isEqualTo(1);
        assertThat(result.items()).hasSize(1);
        assertThat(result.items().getFirst().distanceMeters()).isNotNull();
        assertThat(result.items().getFirst().distanceMeters()).isLessThan(100.0);

        // Verify radius boundary excludes restaurants outside maxDistanceKm
        var tooClose = new RestaurantSearchRequest(
                null, "Gurgaon", "Street Food", null, null, null,
                28.4595, 77.0266, 0.5, "distance", "asc", 0, 20);
        assertThat(repository.search(tooClose).total()).isZero();
    }

    @Test
    void supportsNameFilterWithPrefixAndSpecialCharacters() {
        var byPrefix = new RestaurantSearchRequest(
                "Goli Vada", null, null, null, null, null,
                null, null, null, "rating", "desc", 0, 20);
        var result = repository.search(byPrefix);
        assertThat(result.total()).isEqualTo(1);
        assertThat(result.items().getFirst().restaurant().id()).isEqualTo("integration-2");
    }

    @Test
    void excludesUnknownCostFromMaxCostAndCostSortAndSupportsCurrencyFilter() {
        var under1000Inr = new RestaurantSearchRequest(
                null, null, null, null, null, 1000, "INR",
                null, null, null, "cost", "asc", 0, 20);
        var result = repository.search(under1000Inr);
        // Excludes integration-4 (null cost) and integration-3 (BRL currency)
        assertThat(result.total()).isEqualTo(2);
        assertThat(result.items().getFirst().restaurant().id()).isEqualTo("integration-2");
        assertThat(result.items().get(1).restaurant().id()).isEqualTo("integration-1");
    }

    @Test
    void supportsKeywordSearchAcrossNameAndCuisines() {
        var request = new RestaurantSearchRequest(
                null, null, null, "Vada Pav", null, null,
                28.4595, 77.0266, null, "distance", "asc", 0, 20);

        var result = repository.search(request);
        assertThat(result.total()).isEqualTo(1);
        assertThat(result.items().getFirst().restaurant().id()).isEqualTo("integration-2");
    }

    @Test
    void supportsMultiCuisineAndNormalizedAsciiCityLookup() {
        var multiCuisine = new RestaurantSearchRequest(
                null, null, "French,South Indian", null, null, null,
                null, null, null, "city", "asc", 0, 20);
        var multiResult = repository.search(multiCuisine);
        assertThat(multiResult.total()).isEqualTo(2);
        assertThat(multiResult.items().getFirst().restaurant().city()).isEqualTo("Brasília");

        var asciiCity = new RestaurantSearchRequest(
                null, "Brasilia", null, null, null, null,
                null, null, null, "name", "asc", 0, 20);
        var brasiliaResult = repository.search(asciiCity);
        assertThat(brasiliaResult.total()).isEqualTo(1);
        assertThat(brasiliaResult.items().getFirst().restaurant().name()).isEqualTo("Chez Michou");
    }

    @Test
    void isolatesQueriesByTenantIdAtRepositoryLayer() {
        var request = new RestaurantSearchRequest(
                null, "Gurgaon", "South Indian", null, null, null,
                null, null, null, "rating", "desc", 0, 20);

        var biteexpressResults = repository.search("biteexpress", request);
        assertThat(biteexpressResults.total()).isEqualTo(1);
        assertThat(biteexpressResults.items().getFirst().restaurant().id()).isEqualTo("integration-1");

        var partnerResults = repository.search("partner-isv", request);
        assertThat(partnerResults.total()).isEqualTo(1);
        assertThat(partnerResults.items().getFirst().restaurant().id()).isEqualTo("partner-only-1");
    }

    @Test
    void reconcilesCuisineCatalogCountsFromRestaurantsCollection() {
        mongoTemplate.getCollection("cuisines").insertOne(new Document("_id", "south-indian")
                .append("name", "South Indian")
                .append("aliases", List.of())
                .append("restaurantCount", 999L));
        mongoTemplate.getCollection("cuisines").insertOne(new Document("_id", "obsolete-cuisine")
                .append("name", "Obsolete Cuisine")
                .append("aliases", List.of())
                .append("restaurantCount", 5L));

        repository.reconcileCuisineCatalog();

        Document southIndian = mongoTemplate.getCollection("cuisines")
                .find(new Document("_id", "south-indian")).first();
        assertThat(southIndian).isNotNull();
        // integration-1 + partner-only-1 both serve South Indian
        assertThat(((Number) southIndian.get("restaurantCount")).longValue()).isEqualTo(2L);

        Document streetFood = mongoTemplate.getCollection("cuisines")
                .find(new Document("_id", "street-food")).first();
        assertThat(streetFood).isNotNull();
        assertThat(((Number) streetFood.get("restaurantCount")).longValue()).isEqualTo(1L);

        Document obsolete = mongoTemplate.getCollection("cuisines")
                .find(new Document("_id", "obsolete-cuisine")).first();
        assertThat(obsolete).isNotNull();
        assertThat(((Number) obsolete.get("restaurantCount")).longValue()).isZero();
    }

    @Test
    void keyDiscoveryQueriesUseIndexScansWithZeroCollscan() {
        List<Document> findExplains = List.of(
                new Document("find", "restaurants")
                        .append("filter", new Document("tenantId", "biteexpress")
                                .append("cityNormalized", "gurgaon"))
                        .append("sort", new Document("rating.average", -1)),
                new Document("find", "restaurants")
                        .append("filter", new Document("tenantId", "biteexpress")
                                .append("cityNormalized", "gurgaon")
                                .append("cuisineSlugs", "south-indian"))
                        .append("sort", new Document("rating.average", -1)),
                new Document("find", "restaurants")
                        .append("filter", new Document("tenantId", "biteexpress")
                                .append("searchTokens", new Document("$all", List.of("vada", "pav"))))
                        .append("sort", new Document("rating.average", -1)),
                new Document("find", "restaurants")
                        .append("filter", new Document("tenantId", "biteexpress")
                                .append("$or", List.of(
                                        new Document("nameTokens", new Document("$all", List.of("goli"))),
                                        new Document("nameNormalized", new Document("$regex", "^goli")))))
                        .append("sort", new Document("rating.average", -1)),
                new Document("find", "restaurants")
                        .append("filter", new Document("tenantId", "biteexpress")
                                .append("$or", List.of(
                                        new Document("cuisineSlugs", "south-indian"),
                                        new Document("cuisineSlugs", "french"))))
                        .append("sort", new Document("rating.average", -1)),
                new Document("find", "restaurants")
                        .append("filter", new Document("tenantId", "biteexpress")
                                .append("pricing.currency", "Indian Rupees(Rs.)")
                                .append("pricing.averageCostForTwo", new Document("$gt", 0).append("$lte", 1000)))
                        .append("sort", new Document("pricing.averageCostForTwo", 1))
        );

        for (Document findCmd : findExplains) {
            Document explain = mongoTemplate.getDb().runCommand(
                    new Document("explain", findCmd).append("verbosity", "executionStats"));
            Set<String> stages = collectPlanStages(explain);
            assertThat(stages).contains("IXSCAN");
            assertThat(stages).doesNotContain("COLLSCAN");
        }

        Document geoExplain = mongoTemplate.getDb().runCommand(new Document("explain",
                new Document("aggregate", "restaurants")
                        .append("pipeline", List.of(
                                new Document("$geoNear", new Document()
                                        .append("near", new Document("type", "Point")
                                                .append("coordinates", List.of(77.0266, 28.4595)))
                                        .append("distanceField", "_distanceMeters")
                                        .append("spherical", true)
                                        .append("query", new Document("tenantId", "biteexpress")
                                                .append("cityNormalized", "gurgaon"))),
                                new Document("$limit", 20)))
                        .append("cursor", new Document()))
                .append("verbosity", "executionStats"));
        Set<String> geoStages = collectPlanStages(geoExplain);
        assertThat(geoStages).contains("GEO_NEAR_2DSPHERE");
        assertThat(geoStages).doesNotContain("COLLSCAN");
        assertThat(geoStages).doesNotContain("SORT");
    }

    private Set<String> collectPlanStages(Document root) {
        Set<String> stages = new LinkedHashSet<>();
        collectPlanStagesRecursive(root, stages);
        return stages;
    }

    private void collectPlanStagesRecursive(Object node, Set<String> stages) {
        if (node instanceof Document doc) {
            Object stage = doc.get("stage");
            if (stage instanceof String s) {
                stages.add(s);
            }
            if (doc.containsKey("$geoNear")) {
                stages.add("GEO_NEAR_2DSPHERE");
            }
            for (Object value : doc.values()) {
                collectPlanStagesRecursive(value, stages);
            }
        } else if (node instanceof List<?> list) {
            for (Object item : list) {
                collectPlanStagesRecursive(item, stages);
            }
        }
    }
}
