package com.biteexpress.api;

import com.biteexpress.api.model.RestaurantDocument;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RestaurantDocumentTest {
    @Test
    void populatesDefaultTenantSchemaVersionAndDataQualityFlags() {
        RestaurantDocument flagged = RestaurantDocument.create(
                "1", "   ", 1,
                "Test Spot", "1 Rd", "Gurgaon", null, null, "India", 1,
                null, List.of(),
                new RestaurantDocument.Pricing(0, "Indian Rupees(Rs.)", 1),
                new RestaurantDocument.Operations(false, false, false, false),
                new RestaurantDocument.Rating(0.0, 10, "White", "Not rated"),
                List.of("SUSPECT_COORDINATES")
        );

        assertThat(flagged.tenantId()).isEqualTo(RestaurantDocument.DEFAULT_TENANT_ID);
        assertThat(flagged.schemaVersion()).isEqualTo(RestaurantDocument.CURRENT_SCHEMA_VERSION);
        assertThat(flagged.dataQualityFlags())
                .containsExactlyInAnyOrder("SUSPECT_COORDINATES", "MISSING_CUISINES", "UNKNOWN_COST", "UNRATED");
        assertThat(flagged.rating().rated()).isFalse();

        RestaurantDocument missingLoc = RestaurantDocument.create(
                "2", "Valid Spot", "1 Rd", "Gurgaon", null, null, "India", 1,
                null,
                List.of(new RestaurantDocument.CuisineRef("cafe", "Cafe")),
                new RestaurantDocument.Pricing(500, "Indian Rupees(Rs.)", 1),
                new RestaurantDocument.Operations(false, false, false, false),
                new RestaurantDocument.Rating(4.2, 50, "Green", "Good")
        );
        assertThat(missingLoc.dataQualityFlags()).containsExactly("MISSING_LOCATION");
        assertThat(missingLoc.rating().rated()).isTrue();
    }

    @Test
    void ratingIsRatedRequiresPositiveAverageAndNonNotRatedText() {
        assertThat(RestaurantDocument.Rating.isRated(0.0, "Good")).isFalse();
        assertThat(RestaurantDocument.Rating.isRated(3.8, "Not rated")).isFalse();
        assertThat(RestaurantDocument.Rating.isRated(3.8, "Very Good")).isTrue();
        assertThat(RestaurantDocument.Rating.isRated(3.8, null)).isTrue();
    }
}
