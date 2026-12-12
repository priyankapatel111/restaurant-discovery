package com.biteexpress.api.ingestion;

public interface ImportLeaseLock {
    AcquireOutcome tryAcquire(String datasetVersion, String datasetName, String tenantId, String ownerId, long leaseDurationMs);

    boolean renew(String datasetVersion, String ownerId, long leaseDurationMs);

    void markCompleted(String datasetVersion, String ownerId, long processedRows);

    void markFailed(String datasetVersion, String ownerId, Exception failure);

    enum AcquireOutcome {
        ACQUIRED,
        ALREADY_COMPLETED,
        HELD_BY_OTHER
    }
}
