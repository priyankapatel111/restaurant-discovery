package com.biteexpress.api;

import com.biteexpress.api.dto.RestaurantSearchRequest;
import com.biteexpress.api.ingestion.DataImportRunner;
import com.biteexpress.api.ingestion.ImportLeaseLock;
import com.biteexpress.api.ingestion.RestaurantDatasetReader;
import com.biteexpress.api.ingestion.impl.DatasetImportServiceImpl;
import com.biteexpress.api.model.RestaurantDocument;
import com.biteexpress.api.repository.RestaurantRepository;
import com.biteexpress.api.service.RestaurantService;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.Date;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
class DataImportIntegrationTest extends AbstractMongoIntegrationTest {
    @Autowired MongoTemplate mongoTemplate;
    @Autowired RestaurantRepository restaurantRepository;
    @Autowired RestaurantService restaurantService;
    @Autowired DataImportRunner dataImportRunner;
    @Autowired ImportLeaseLock importLeaseLock;

    @Test
    void importsFullKaggleDatasetCleansAnomaliesAndAnswersRealQueries() {
        var restaurants = mongoTemplate.getCollection("restaurants");
        long totalDocs = restaurants.countDocuments();
        assertThat(totalDocs).isEqualTo(9551L);

        long versionedDocs = restaurants.countDocuments(
                new Document("tenantId", "biteexpress").append("schemaVersion", 1));
        assertThat(versionedDocs).isEqualTo(9551L);

        // 497 rows with (0,0) + 2 rows with single zero + 1 out-of-country suspect coord (ID 18419884)
        long missingLocations = restaurants.countDocuments(new Document("location", null));
        assertThat(missingLocations).isEqualTo(500L);
        assertThat(restaurants.countDocuments(new Document("dataQualityFlags", "SUSPECT_COORDINATES")))
                .isEqualTo(1L);

        // Situation 1: 18 rows with Average Cost for two == 0 stored as null/unknown
        long unknownCost = restaurants.countDocuments(new Document("pricing.averageCostForTwo", null));
        assertThat(unknownCost).isEqualTo(18L);
        assertThat(restaurants.countDocuments(new Document("dataQualityFlags", "UNKNOWN_COST")))
                .isEqualTo(18L);

        // Situation 3: Mojibake currency ("Pounds(\u008c£)") repaired and unrated rows flagged
        assertThat(restaurants.countDocuments(new Document("pricing.currency", "Pounds(£)"))).isEqualTo(80L);
        assertThat(restaurants.countDocuments(new Document("rating.rated", false))).isEqualTo(2148L);
        assertThat(mongoTemplate.getCollection("countries").find(new Document("_id", 162)).first().getString("name"))
                .isEqualTo("Philippines");
        assertThat(mongoTemplate.getCollection("cuisines").countDocuments()).isGreaterThan(50L);

        var vadaPavGeo = restaurantService.naturalLanguageSearch(
                "Nearest place that serves Vada Pav",
                new RestaurantSearchRequest(null, null, null, null, null, null,
                        28.4595, 77.0266, null, null, null, 0, 10));
        // 13 total Vada Pav places in zomato.csv, 2 of which have missing (0,0) coordinates
        assertThat(vadaPavGeo.total()).isEqualTo(11L);
        assertThat(vadaPavGeo.results()).isNotEmpty();
        assertThat(vadaPavGeo.results().getFirst().distanceKm()).isNotNull();
        assertThat(vadaPavGeo.hasNext()).isTrue();
        assertThat(vadaPavGeo.nextPage()).isEqualTo(1);

        var vadaPavAll = restaurantService.search(new RestaurantSearchRequest(
                null, null, null, "Vada Pav", null, null,
                null, null, null, "rating", "desc", 0, 20));
        assertThat(vadaPavAll.total()).isEqualTo(13L);
        assertThat(vadaPavAll.hasNext()).isFalse();
        assertThat(vadaPavAll.nextPage()).isNull();

        var gurgaonPage0 = restaurantService.search(new RestaurantSearchRequest(
                null, "Gurgaon", null, null, null, null,
                null, null, null, "rating", "desc", 0, 20));
        assertThat(gurgaonPage0.total()).isGreaterThan(20L);
        assertThat(gurgaonPage0.results()).hasSize(20);
        assertThat(gurgaonPage0.hasNext()).isTrue();
        assertThat(gurgaonPage0.nextPage()).isEqualTo(1);

        var brasilia = restaurantService.search(new RestaurantSearchRequest(
                null, "Brasilia", null, null, null, null,
                null, null, null, "rating", "desc", 0, 10));
        assertThat(brasilia.total()).isEqualTo(20L);

        // Cost sort requires explicit currency and excludes unknown/null costs
        var cheapestInr = restaurantService.search(new RestaurantSearchRequest(
                null, null, null, null, null, null, "INR",
                null, null, null, "cost", "asc", 0, 5));
        assertThat(cheapestInr.total()).isEqualTo(8652L - 9L);
        assertThat(cheapestInr.results()).allSatisfy(r -> assertThat(r.country()).isEqualTo("India"));

        // Cost sort without currency must be rejected to prevent cross-currency raw comparison
        assertThatThrownBy(() -> restaurantService.search(new RestaurantSearchRequest(
                null, null, null, null, null, null,
                null, null, null, "cost", "asc", 0, 5)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("currency");
    }

    @Test
    void reRunningImportIsIdempotentAndHandlesConcurrentStartupsAndExpiredLeases() throws Exception {
        var restaurants = mongoTemplate.getCollection("restaurants");
        var importRuns = mongoTemplate.getCollection(DataImportRunner.IMPORT_RUNS_COLLECTION);
        Document originalCompletedDoc = importRuns.find(new Document("_id", DataImportRunner.DATASET_VERSION)).first();

        // 1. Re-running on COMPLETED state is a no-op and preserves 9551 rows
        dataImportRunner.run(new DefaultApplicationArguments());
        assertThat(restaurants.countDocuments()).isEqualTo(9551L);

        // Use a lightweight stub reader so lease-coordination tests verify real Mongo atomic locks
        // without re-parsing and upserting 9,551 CSV rows multiple times.
        RestaurantDatasetReader noopReader = new RestaurantDatasetReader() {
            @Override
            public Map<Integer, String> countryNames() {
                return Map.of();
            }

            @Override
            public long readRestaurants(String tenantId, Consumer<RestaurantDocument> consumer) {
                return 0L;
            }
        };

        try {
            // 2. Concurrent runners coordinate cleanly via atomic distributed lock
            importRuns.deleteMany(new Document("_id", DataImportRunner.DATASET_VERSION));
            DatasetImportServiceImpl serviceA = new DatasetImportServiceImpl(
                    mongoTemplate, restaurantRepository, importLeaseLock, noopReader,
                    "biteexpress", "instance-a", 15_000L, 50L, 30_000L);
            DatasetImportServiceImpl serviceB = new DatasetImportServiceImpl(
                    mongoTemplate, restaurantRepository, importLeaseLock, noopReader,
                    "biteexpress", "instance-b", 15_000L, 50L, 30_000L);

            CountDownLatch startGate = new CountDownLatch(1);
            ExecutorService pool = Executors.newFixedThreadPool(2);
            try {
                Callable<Void> taskA = () -> {
                    startGate.await();
                    serviceA.importIfNeeded();
                    return null;
                };
                Callable<Void> taskB = () -> {
                    startGate.await();
                    serviceB.importIfNeeded();
                    return null;
                };
                Future<Void> fA = pool.submit(taskA);
                Future<Void> fB = pool.submit(taskB);
                startGate.countDown();
                fA.get();
                fB.get();
            } finally {
                pool.shutdownNow();
            }

            assertThat(restaurants.countDocuments()).isEqualTo(9551L);
            Document completedDoc = importRuns.find(new Document("_id", DataImportRunner.DATASET_VERSION)).first();
            assertThat(completedDoc).isNotNull();
            assertThat(completedDoc.getString("status")).isEqualTo(DataImportRunner.STATUS_COMPLETED);
            assertThat(completedDoc.getString("ownerId")).isIn("instance-a", "instance-b");

            // 3. Expired IN_PROGRESS lease from a crashed instance is recovered safely
            importRuns.deleteMany(new Document("_id", DataImportRunner.DATASET_VERSION));
            importRuns.insertOne(new Document("_id", DataImportRunner.DATASET_VERSION)
                    .append("status", DataImportRunner.STATUS_IN_PROGRESS)
                    .append("ownerId", "crashed-instance")
                    .append("leaseExpiresAt", new Date(System.currentTimeMillis() - 5_000L)));

            DatasetImportServiceImpl recoveryService = new DatasetImportServiceImpl(
                    mongoTemplate, restaurantRepository, importLeaseLock, noopReader,
                    "biteexpress", "recovery-instance", 15_000L, 50L, 30_000L);
            recoveryService.importIfNeeded();

            Document recovered = importRuns.find(new Document("_id", DataImportRunner.DATASET_VERSION)).first();
            assertThat(recovered).isNotNull();
            assertThat(recovered.getString("status")).isEqualTo(DataImportRunner.STATUS_COMPLETED);
            assertThat(recovered.getString("ownerId")).isEqualTo("recovery-instance");
            assertThat(restaurants.countDocuments()).isEqualTo(9551L);

            // 4. Bounded wait prevents indefinite hanging if another active instance holds an unexpired lease
            importRuns.deleteMany(new Document("_id", DataImportRunner.DATASET_VERSION));
            importRuns.insertOne(new Document("_id", DataImportRunner.DATASET_VERSION)
                    .append("status", DataImportRunner.STATUS_IN_PROGRESS)
                    .append("ownerId", "active-other-instance")
                    .append("leaseExpiresAt", new Date(System.currentTimeMillis() + 60_000L)));

            DatasetImportServiceImpl boundedWaitService = new DatasetImportServiceImpl(
                    mongoTemplate, restaurantRepository, importLeaseLock, noopReader,
                    "biteexpress", "waiting-instance", 15_000L, 50L, 200L);
            assertThatThrownBy(boundedWaitService::importIfNeeded)
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("Timed out waiting");
        } finally {
            if (originalCompletedDoc != null) {
                importRuns.replaceOne(
                        new Document("_id", DataImportRunner.DATASET_VERSION),
                        originalCompletedDoc);
            }
        }
    }
}
