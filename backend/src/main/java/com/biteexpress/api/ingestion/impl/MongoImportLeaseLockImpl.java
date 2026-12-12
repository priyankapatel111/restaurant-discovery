package com.biteexpress.api.ingestion.impl;

import com.biteexpress.api.ingestion.DataImportRunner;
import com.biteexpress.api.ingestion.ImportLeaseLock;
import com.biteexpress.api.model.RestaurantDocument;
import com.mongodb.ErrorCategory;
import com.mongodb.MongoCommandException;
import com.mongodb.MongoWriteException;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.mongodb.client.model.ReturnDocument;
import com.mongodb.client.result.UpdateResult;
import org.bson.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Component;

import java.util.Date;
import java.util.List;

@Component
@ConditionalOnProperty(name = "app.data-import.enabled", havingValue = "true", matchIfMissing = true)
public class MongoImportLeaseLockImpl implements ImportLeaseLock {
    private static final Logger log = LoggerFactory.getLogger(MongoImportLeaseLockImpl.class);
    private static final int DUPLICATE_KEY_CODE = 11000;

    private final MongoTemplate mongoTemplate;

    public MongoImportLeaseLockImpl(MongoTemplate mongoTemplate) {
        this.mongoTemplate = mongoTemplate;
    }

    @Override
    public AcquireOutcome tryAcquire(
            String datasetVersion,
            String datasetName,
            String tenantId,
            String ownerId,
            long leaseDurationMs) {
        MongoCollection<Document> runs = mongoTemplate.getCollection(DataImportRunner.IMPORT_RUNS_COLLECTION);
        Document existing = runs.find(new Document("_id", datasetVersion)).first();
        if (existing != null && DataImportRunner.STATUS_COMPLETED.equals(existing.getString("status"))) {
            return AcquireOutcome.ALREADY_COMPLETED;
        }

        Date now = new Date();
        Date expiresAt = new Date(now.getTime() + leaseDurationMs);
        Document filter = new Document("_id", datasetVersion)
                .append("$or", List.of(
                        new Document("status", DataImportRunner.STATUS_FAILED),
                        new Document("status", DataImportRunner.STATUS_IN_PROGRESS)
                                .append("leaseExpiresAt", new Document("$lte", now))
                ));

        Document update = new Document()
                .append("$set", new Document()
                        .append("dataset", datasetName)
                        .append("tenantId", tenantId)
                        .append("schemaVersion", RestaurantDocument.CURRENT_SCHEMA_VERSION)
                        .append("status", DataImportRunner.STATUS_IN_PROGRESS)
                        .append("ownerId", ownerId)
                        .append("startedAt", now)
                        .append("heartbeatAt", now)
                        .append("leaseExpiresAt", expiresAt))
                .append("$unset", new Document("error", "").append("failedAt", ""));

        try {
            Document claimed = runs.findOneAndUpdate(
                    filter,
                    update,
                    new FindOneAndUpdateOptions().upsert(true).returnDocument(ReturnDocument.AFTER));
            if (claimed != null && ownerId.equals(claimed.getString("ownerId"))
                    && DataImportRunner.STATUS_IN_PROGRESS.equals(claimed.getString("status"))) {
                return AcquireOutcome.ACQUIRED;
            }
        } catch (MongoWriteException ex) {
            if (ex.getError().getCategory() != ErrorCategory.DUPLICATE_KEY) {
                throw ex;
            }
        } catch (MongoCommandException ex) {
            if (ex.getErrorCode() != DUPLICATE_KEY_CODE) {
                throw ex;
            }
        }

        Document latest = runs.find(new Document("_id", datasetVersion)).first();
        if (latest != null && DataImportRunner.STATUS_COMPLETED.equals(latest.getString("status"))) {
            return AcquireOutcome.ALREADY_COMPLETED;
        }
        return AcquireOutcome.HELD_BY_OTHER;
    }

    @Override
    public boolean renew(String datasetVersion, String ownerId, long leaseDurationMs) {
        Date now = new Date();
        Date expiresAt = new Date(now.getTime() + leaseDurationMs);
        UpdateResult result = mongoTemplate.getCollection(DataImportRunner.IMPORT_RUNS_COLLECTION).updateOne(
                new Document("_id", datasetVersion)
                        .append("ownerId", ownerId)
                        .append("status", DataImportRunner.STATUS_IN_PROGRESS),
                new Document("$set", new Document("heartbeatAt", now).append("leaseExpiresAt", expiresAt))
        );
        return result.getMatchedCount() > 0;
    }

    @Override
    public void markCompleted(String datasetVersion, String ownerId, long processedRows) {
        Date now = new Date();
        UpdateResult result = mongoTemplate.getCollection(DataImportRunner.IMPORT_RUNS_COLLECTION).updateOne(
                new Document("_id", datasetVersion)
                        .append("ownerId", ownerId)
                        .append("status", DataImportRunner.STATUS_IN_PROGRESS),
                new Document()
                        .append("$set", new Document()
                                .append("status", DataImportRunner.STATUS_COMPLETED)
                                .append("processedRows", processedRows)
                                .append("completedAt", now))
                        .append("$unset", new Document("leaseExpiresAt", ""))
        );
        if (result.getMatchedCount() == 0) {
            throw new IllegalStateException("Cannot mark dataset import COMPLETED; lock ownership lost for " + ownerId);
        }
    }

    @Override
    public void markFailed(String datasetVersion, String ownerId, Exception failure) {
        try {
            mongoTemplate.getCollection(DataImportRunner.IMPORT_RUNS_COLLECTION).updateOne(
                    new Document("_id", datasetVersion)
                            .append("ownerId", ownerId)
                            .append("status", DataImportRunner.STATUS_IN_PROGRESS),
                    new Document()
                            .append("$set", new Document()
                                    .append("status", DataImportRunner.STATUS_FAILED)
                                    .append("failedAt", new Date())
                                    .append("error", failure.getMessage() == null
                                            ? failure.getClass().getSimpleName()
                                            : failure.getMessage()))
                            .append("$unset", new Document("leaseExpiresAt", ""))
            );
        } catch (Exception ex) {
            log.error("Failed to mark import_runs failure state for owner {}", ownerId, ex);
        }
    }
}
