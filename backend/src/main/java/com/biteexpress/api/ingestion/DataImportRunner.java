package com.biteexpress.api.ingestion;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

@Component
@Order(2)
@ConditionalOnProperty(name = "app.data-import.enabled", havingValue = "true", matchIfMissing = true)
public class DataImportRunner implements ApplicationRunner {
    public static final String DATASET_VERSION = "zomato-kaggle-v4";
    public static final String IMPORT_RUNS_COLLECTION = "import_runs";
    public static final String STATUS_IN_PROGRESS = "IN_PROGRESS";
    public static final String STATUS_COMPLETED = "COMPLETED";
    public static final String STATUS_FAILED = "FAILED";

    private final DatasetImportService datasetImportService;

    public DataImportRunner(DatasetImportService datasetImportService) {
        this.datasetImportService = datasetImportService;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        datasetImportService.importIfNeeded();
    }
}
