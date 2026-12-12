package com.biteexpress.api;

import com.biteexpress.api.dto.RestaurantSearchRequest;
import com.biteexpress.api.model.RestaurantDocument;
import com.biteexpress.api.validation.RestaurantRequestValidator;
import com.biteexpress.api.validation.impl.RestaurantRequestValidatorImpl;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RestaurantRequestValidatorImplTest {
    private final RestaurantRequestValidator validator = new RestaurantRequestValidatorImpl();

    @Test
    void validatesSearchParameterCombinations() {
        assertThatThrownBy(() -> validator.validateSearch(null))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> validator.validateSearch(searchWith(28.45, null, null, null, null, null, null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("together");

        assertThatThrownBy(() -> validator.validateSearch(searchWith(null, null, 5.0, null, null, null, null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("maxDistanceKm");

        assertThatThrownBy(() -> validator.validateSearch(searchWith(null, null, null, "distance", null, null, null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("sort=distance");

        assertThatThrownBy(() -> validator.validateSearch(searchWith(null, null, null, "unknown", null, null, null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unsupported sort field");

        assertThatThrownBy(() -> validator.validateSearch(searchWith(null, null, null, "rating", "sideways", null, null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("order must be asc or desc");

        assertThatThrownBy(() -> validator.validateSearch(searchWith(null, null, null, null, null, 500, null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("currency is required");

        assertThatThrownBy(() -> validator.validateSearch(searchWith(null, null, null, "cost", "asc", null, " ")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("currency is required");

        validator.validateSearch(searchWith(28.45, 77.02, 5.0, "distance", "asc", 500, "INR"));
    }

    @Test
    void validatesAndBuildsGeoPointCoordinates() {
        assertThat(validator.validateAndBuildLocation(null, null, 1)).isNull();

        assertThatThrownBy(() -> validator.validateAndBuildLocation(28.45, null, 1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> validator.validateAndBuildLocation(0.0, 77.02, 1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("0.0");
        assertThatThrownBy(() -> validator.validateAndBuildLocation(Double.NaN, 77.02, 1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> validator.validateAndBuildLocation(95.0, 77.02, 1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> validator.validateAndBuildLocation(34.0, 35.0, 1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("countryCode=1");

        RestaurantDocument.GeoPoint point = validator.validateAndBuildLocation(28.4595, 77.0266, 1);
        assertThat(point).isNotNull();
        assertThat(point.type()).isEqualTo("Point");
        assertThat(point.coordinates()).containsExactly(77.0266, 28.4595);
    }

    private RestaurantSearchRequest searchWith(
            Double lat, Double lon, Double maxDistanceKm,
            String sort, String order, Integer maxCost, String currency) {
        return new RestaurantSearchRequest(
                null, null, null, null, null, maxCost, currency,
                lat, lon, maxDistanceKm, sort, order, 0, 20
        );
    }
}
