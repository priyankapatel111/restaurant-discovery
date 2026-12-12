package com.biteexpress.api.ingestion.impl;

import com.biteexpress.api.ingestion.RestaurantDatasetReader;
import com.biteexpress.api.model.RestaurantDocument;
import com.biteexpress.api.util.RestaurantTextNormalizer;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

@Component
@ConditionalOnProperty(name = "app.data-import.enabled", havingValue = "true", matchIfMissing = true)
public class ZomatoCsvDatasetReaderImpl implements RestaurantDatasetReader {
    // Canonical country mapping (corrects "Phillipines" typo present in source Country-Code.xlsx).
    private static final Map<Integer, String> COUNTRY_NAMES = Map.ofEntries(
            Map.entry(1, "India"), Map.entry(14, "Australia"), Map.entry(30, "Brazil"),
            Map.entry(37, "Canada"), Map.entry(94, "Indonesia"), Map.entry(148, "New Zealand"),
            Map.entry(162, "Philippines"), Map.entry(166, "Qatar"), Map.entry(184, "Singapore"),
            Map.entry(189, "South Africa"), Map.entry(191, "Sri Lanka"), Map.entry(208, "Turkey"),
            Map.entry(214, "UAE"), Map.entry(215, "United Kingdom"), Map.entry(216, "United States")
    );

    private final Resource datasetResource;

    public ZomatoCsvDatasetReaderImpl() {
        this(new ClassPathResource("data/zomato.csv"));
    }

    public ZomatoCsvDatasetReaderImpl(Resource datasetResource) {
        this.datasetResource = datasetResource;
    }

    @Override
    public Map<Integer, String> countryNames() {
        return COUNTRY_NAMES;
    }

    @Override
    public long readRestaurants(String tenantId, Consumer<RestaurantDocument> consumer) throws Exception {
        if (datasetResource == null || !datasetResource.exists()) {
            return 0L;
        }
        long count = 0L;
        try (Reader reader = new InputStreamReader(datasetResource.getInputStream(), StandardCharsets.ISO_8859_1);
             CSVParser parser = CSVFormat.DEFAULT.builder()
                     .setHeader()
                     .setSkipHeaderRecord(true)
                     .setIgnoreEmptyLines(true)
                     .get()
                     .parse(reader)) {
            for (CSVRecord row : parser) {
                consumer.accept(toDocument(row, tenantId));
                count++;
            }
        }
        return count;
    }

    public RestaurantDocument toDocument(CSVRecord r, String tenantId) {
        int countryCode = integer(r, "Country Code");
        double longitude = decimal(r, "Longitude");
        double latitude = decimal(r, "Latitude");

        List<String> extraFlags = new ArrayList<>();
        RestaurantTextNormalizer.CoordinateStatus coordStatus =
                RestaurantTextNormalizer.evaluateCoordinates(latitude, longitude, countryCode);
        RestaurantDocument.GeoPoint location = null;
        if (coordStatus == RestaurantTextNormalizer.CoordinateStatus.VALID) {
            location = new RestaurantDocument.GeoPoint("Point", List.of(longitude, latitude));
        } else if (coordStatus == RestaurantTextNormalizer.CoordinateStatus.SUSPECT_OUT_OF_COUNTRY) {
            extraFlags.add("SUSPECT_COORDINATES");
        }

        int rawCost = integer(r, "Average Cost for two");
        // Treat <= 0 in the source CSV as unrecorded/unknown pricing rather than a literal free meal.
        Integer averageCostForTwo = rawCost > 0 ? rawCost : null;

        List<RestaurantDocument.CuisineRef> cuisines = splitCuisines(r.get("Cuisines"));

        return RestaurantDocument.create(
                r.get("Restaurant ID").trim(),
                tenantId,
                RestaurantDocument.CURRENT_SCHEMA_VERSION,
                repairedText(r, "Restaurant Name"),
                repairedText(r, "Address"),
                repairedText(r, "City"),
                repairedText(r, "Locality"),
                repairedText(r, "Locality Verbose"),
                COUNTRY_NAMES.getOrDefault(countryCode, "Unknown"),
                countryCode,
                location,
                cuisines,
                new RestaurantDocument.Pricing(
                        averageCostForTwo,
                        repairedText(r, "Currency"),
                        integer(r, "Price range")),
                new RestaurantDocument.Operations(
                        yes(r.get("Has Table booking")),
                        yes(r.get("Has Online delivery")),
                        yes(r.get("Is delivering now")),
                        yes(r.get("Switch to order menu"))),
                new RestaurantDocument.Rating(
                        decimal(r, "Aggregate rating"),
                        integer(r, "Votes"),
                        repairedText(r, "Rating color"),
                        repairedText(r, "Rating text")),
                extraFlags
        );
    }

    private List<RestaurantDocument.CuisineRef> splitCuisines(String value) {
        if (value == null || value.isBlank()) {
            return List.of();
        }
        return RestaurantTextNormalizer.parseCuisineList(Arrays.asList(value.split(",")));
    }

    private boolean yes(String value) {
        return "Yes".equalsIgnoreCase(value == null ? "" : value.trim());
    }

    private String repairedText(CSVRecord r, String key) {
        return RestaurantTextNormalizer.repairCsvText(r.get(key));
    }

    private int integer(CSVRecord r, String key) {
        String raw = r.get(key).trim();
        return raw.isEmpty() ? 0 : Integer.parseInt(raw);
    }

    private double decimal(CSVRecord r, String key) {
        String raw = r.get(key).trim();
        return raw.isEmpty() ? 0.0 : Double.parseDouble(raw);
    }
}
