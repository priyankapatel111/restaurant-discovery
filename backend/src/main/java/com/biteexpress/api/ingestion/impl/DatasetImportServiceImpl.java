package com.biteexpress.api.ingestion.impl;

import com.biteexpress.api.ingestion.DataImportRunner;
import com.biteexpress.api.ingestion.DatasetImportService;
import com.biteexpress.api.ingestion.ImportLeaseLock;
import com.biteexpress.api.ingestion.RestaurantDatasetReader;
import com.biteexpress.api.model.CountryDocument;
import com.biteexpress.api.model.RestaurantDocument;
import com.biteexpress.api.repository.RestaurantRepository;
import com.biteexpress.api.tenant.TenantContextProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.mongodb.core.BulkOperations;
import org.springframework.data.mongodb.core.FindAndReplaceOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

import java.lang.management.ManagementFactory;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

@Service
@ConditionalOnProperty(name = "app.data-import.enabled", havingValue = "true", matchIfMissing = true)
public class DatasetImportServiceImpl implements DatasetImportService {
    private static final Logger log = LoggerFactory.getLogger(DatasetImportServiceImpl.class);
    private static final long DEFAULT_LEASE_DURATION_MS = 15_000L;
    private static final long DEFAULT_POLL_INTERVAL_MS = 250L;
    private static final long DEFAULT_MAX_WAIT_MS = 30_000L;
    private static final int BATCH_SIZE = 500;

    private final MongoTemplate mongoTemplate;
    private final RestaurantRepository restaurantRepository;
    private final ImportLeaseLock leaseLock;
    private final RestaurantDatasetReader datasetReader;
    private final String defaultTenantId;
    private final String instanceId;
    private final long leaseDurationMs;
    private final long pollIntervalMs;
    private final long maxWaitMs;

    @Autowired
    public DatasetImportServiceImpl(
            MongoTemplate mongoTemplate,
            RestaurantRepository restaurantRepository,
            ImportLeaseLock leaseLock,
            RestaurantDatasetReader datasetReader,
            TenantContextProvider tenantContextProvider) {
        this(
                mongoTemplate,
                restaurantRepository,
                leaseLock,
                datasetReader,
                tenantContextProvider.currentTenantId(),
                defaultInstanceId(),
                DEFAULT_LEASE_DURATION_MS,
                DEFAULT_POLL_INTERVAL_MS,
                DEFAULT_MAX_WAIT_MS
        );
    }

    public DatasetImportServiceImpl(
            MongoTemplate mongoTemplate,
            RestaurantRepository restaurantRepository,
            ImportLeaseLock leaseLock,
            RestaurantDatasetReader datasetReader,
            String defaultTenantId,
            String instanceId,
            long leaseDurationMs,
            long pollIntervalMs,
            long maxWaitMs) {
        this.mongoTemplate = mongoTemplate;
        this.restaurantRepository = restaurantRepository;
        this.leaseLock = leaseLock;
        this.datasetReader = datasetReader;
        this.defaultTenantId = defaultTenantId;
        this.instanceId = instanceId;
        this.leaseDurationMs = leaseDurationMs;
        this.pollIntervalMs = pollIntervalMs;
        this.maxWaitMs = maxWaitMs;
    }

    @Override
    public void importIfNeeded() throws Exception {
        long deadline = System.currentTimeMillis() + maxWaitMs;
        while (true) {
            ImportLeaseLock.AcquireOutcome outcome = leaseLock.tryAcquire(
                    DataImportRunner.DATASET_VERSION,
                    "zomato.csv",
                    defaultTenantId,
                    instanceId,
                    leaseDurationMs);
            switch (outcome) {
                case ALREADY_COMPLETED -> {
                    return;
                }
                case ACQUIRED -> {
                    executeImportWithLease();
                    return;
                }
                case HELD_BY_OTHER -> {
                    if (System.currentTimeMillis() >= deadline) {
                        throw new IllegalStateException(
                                "Timed out waiting for concurrent dataset import lock on "
                                        + DataImportRunner.DATASET_VERSION);
                    }
                    try {
                        Thread.sleep(pollIntervalMs);
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException("Interrupted while waiting for dataset import completion", ex);
                    }
                }
            }
        }
    }

    private void executeImportWithLease() throws Exception {
        AtomicBoolean leaseLost = new AtomicBoolean(false);
        long renewalIntervalMs = Math.max(100L, leaseDurationMs / 3L);
        ScheduledExecutorService renewer = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "dataset-import-lease-renewer");
            thread.setDaemon(true);
            return thread;
        });

        renewer.scheduleAtFixedRate(() -> {
            try {
                if (!leaseLock.renew(DataImportRunner.DATASET_VERSION, instanceId, leaseDurationMs)) {
                    leaseLost.set(true);
                    log.warn("Import lease for {} was lost by owner {}", DataImportRunner.DATASET_VERSION, instanceId);
                }
            } catch (Exception ex) {
                log.warn("Failed to renew dataset import lease for owner {}: {}", instanceId, ex.getMessage());
            }
        }, renewalIntervalMs, renewalIntervalMs, TimeUnit.MILLISECONDS);

        try {
            long processed = importDataset(leaseLost);
            if (leaseLost.get()) {
                throw new IllegalStateException("Lost dataset import lock ownership during execution");
            }
            leaseLock.markCompleted(DataImportRunner.DATASET_VERSION, instanceId, processed);
            log.info("Imported {} restaurant rows for dataset version {} (owner={})",
                    processed, DataImportRunner.DATASET_VERSION, instanceId);
        } catch (Exception ex) {
            leaseLock.markFailed(DataImportRunner.DATASET_VERSION, instanceId, ex);
            throw ex;
        } finally {
            renewer.shutdownNow();
        }
    }

    private long importDataset(AtomicBoolean leaseLost) throws Exception {
        seedCountries();

        AtomicReference<BulkOperations> bulkRef = new AtomicReference<>(
                mongoTemplate.bulkOps(BulkOperations.BulkMode.UNORDERED, RestaurantDocument.class));
        AtomicInteger batchCount = new AtomicInteger(0);

        long processed = datasetReader.readRestaurants(defaultTenantId, document -> {
            if (leaseLost.get()) {
                throw new IllegalStateException("Aborted import after losing lock ownership");
            }
            bulkRef.get().replaceOne(
                    Query.query(Criteria.where("_id").is(document.id())),
                    document,
                    FindAndReplaceOptions.options().upsert());
            if (batchCount.incrementAndGet() >= BATCH_SIZE) {
                bulkRef.get().execute();
                bulkRef.set(mongoTemplate.bulkOps(BulkOperations.BulkMode.UNORDERED, RestaurantDocument.class));
                batchCount.set(0);
            }
        });

        if (batchCount.get() > 0) {
            bulkRef.get().execute();
        }
        if (processed > 0) {
            restaurantRepository.reconcileCuisineCatalog();
        }
        return processed;
    }

    private void seedCountries() {
        var countryNames = datasetReader.countryNames();
        if (countryNames == null || countryNames.isEmpty()) {
            return;
        }
        BulkOperations bulk = mongoTemplate.bulkOps(BulkOperations.BulkMode.UNORDERED, CountryDocument.class);
        for (var entry : countryNames.entrySet()) {
            bulk.upsert(
                    Query.query(Criteria.where("_id").is(entry.getKey())),
                    new Update().set("name", entry.getValue()));
        }
        bulk.execute();
    }

    private static String defaultInstanceId() {
        return ManagementFactory.getRuntimeMXBean().getName() + "-" + UUID.randomUUID();
    }
}
