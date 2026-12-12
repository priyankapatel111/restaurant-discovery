package com.biteexpress.api;

import com.biteexpress.api.model.RestaurantDocument;
import com.biteexpress.api.util.RestaurantTextNormalizer;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RestaurantTextNormalizerTest {
    @Test
    void repairsMojibakeNormalizesDiacriticsAndEscapesRegexForIxscan() {
        assertThat(RestaurantTextNormalizer.repairCsvText("Pounds(\u008c£)")).isEqualTo("Pounds(£)");
        assertThat(RestaurantTextNormalizer.repairCsvText("Brasí_lia")).isEqualTo("Brasília");
        assertThat(RestaurantTextNormalizer.repairCsvText("Sí£o Paulo")).isEqualTo("São Paulo");
        assertThat(RestaurantTextNormalizer.repairCsvText("ÛÁstanbul")).isEqualTo("Istanbul");
        assertThat(RestaurantTextNormalizer.repairCsvText(null)).isNull();

        assertThat(RestaurantTextNormalizer.normalizeForSearch("  Brasí_lia  ")).isEqualTo("brasilia");
        assertThat(RestaurantTextNormalizer.escapeRegex("a+b.(c)[1]"))
                .isEqualTo("a\\+b\\.\\(c\\)\\[1\\]");
        assertThat(RestaurantTextNormalizer.escapeRegex("a+b")).doesNotContain("\\Q");
    }

    @Test
    void normalizesCurrenciesCoordinatesSlugsAndTokens() {
        assertThat(RestaurantTextNormalizer.normalizeCurrencyFilter("INR")).isEqualTo("Indian Rupees(Rs.)");
        assertThat(RestaurantTextNormalizer.normalizeCurrencyFilter("₹")).isEqualTo("Indian Rupees(Rs.)");
        assertThat(RestaurantTextNormalizer.normalizeCurrencyFilter("usd")).isEqualTo("Dollar($)");
        assertThat(RestaurantTextNormalizer.normalizeCurrencyFilter("GBP")).isEqualTo("Pounds(£)");
        assertThat(RestaurantTextNormalizer.normalizeCurrencyFilter("CUSTOM")).isEqualTo("CUSTOM");

        assertThat(RestaurantTextNormalizer.evaluateCoordinates(null, 77.0, 1))
                .isEqualTo(RestaurantTextNormalizer.CoordinateStatus.MISSING);
        assertThat(RestaurantTextNormalizer.evaluateCoordinates(0.0, 77.0, 1))
                .isEqualTo(RestaurantTextNormalizer.CoordinateStatus.PLACEHOLDER_ZERO);
        assertThat(RestaurantTextNormalizer.evaluateCoordinates(91.0, 77.0, 1))
                .isEqualTo(RestaurantTextNormalizer.CoordinateStatus.INVALID);
        assertThat(RestaurantTextNormalizer.evaluateCoordinates(34.0, 35.0, 1))
                .isEqualTo(RestaurantTextNormalizer.CoordinateStatus.SUSPECT_OUT_OF_COUNTRY);
        assertThat(RestaurantTextNormalizer.evaluateCoordinates(28.4595, 77.0266, 1))
                .isEqualTo(RestaurantTextNormalizer.CoordinateStatus.VALID);

        assertThat(RestaurantTextNormalizer.slug("North Indian!")).isEqualTo("north-indian");
        assertThat(RestaurantTextNormalizer.tokenize("Goli Vada Pav No. 1"))
                .containsExactly("goli", "vada", "pav", "no", "1");

        var cuisines = RestaurantTextNormalizer.parseCuisineList(List.of("North Indian", "north indian", " "));
        assertThat(cuisines).containsExactly(new RestaurantDocument.CuisineRef("north-indian", "North Indian"));
        assertThat(RestaurantTextNormalizer.extractCuisineSlugs(cuisines)).containsExactly("north-indian");
        assertThat(RestaurantTextNormalizer.extractCuisineTokens(cuisines))
                .containsExactly("north-indian", "north", "indian");
        assertThat(RestaurantTextNormalizer.buildSearchTokens("Dakshin", "Gurgaon", "Cyber Hub", cuisines))
                .contains("dakshin", "gurgaon", "cyber", "hub", "north", "indian");
    }
}
