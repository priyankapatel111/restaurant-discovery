package com.biteexpress.api;

import com.biteexpress.api.dto.CreateRestaurantRequest;
import com.biteexpress.api.dto.RestaurantDetailResponse;
import com.biteexpress.api.dto.RestaurantResponse;
import com.biteexpress.api.mapper.RestaurantMapper;
import com.biteexpress.api.mapper.impl.RestaurantMapperImpl;
import com.biteexpress.api.model.RestaurantDocument;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RestaurantMapperImplTest {
    private final RestaurantMapper mapper = new RestaurantMapperImpl();

    @Test
    void mapsNewDocumentWithNormalizedCurrencyAndRepairedText() {
        var request = new CreateRestaurantRequest(
                "  Caf\u00e9 \u008c£  ", "10 Main Rd", "Brasí_lia", "Asa Norte", "Asa Norte, Brasília",
                "Brazil", 30, -15.79, -47.88, List.of("French", "Cafe"),
                80, "BRL", 2, true, false, false, false,
                4.4, 25, "Green", "Very Good"
        );
        var location = new RestaurantDocument.GeoPoint("Point", List.of(-47.88, -15.79));

        RestaurantDocument doc = mapper.toNewDocument("id-1", "tenant-1", request, location);
        assertThat(doc.id()).isEqualTo("id-1");
        assertThat(doc.tenantId()).isEqualTo("tenant-1");
        assertThat(doc.city()).isEqualTo("Brasília");
        assertThat(doc.cityNormalized()).isEqualTo("brasilia");
        assertThat(doc.pricing().currency()).isEqualTo("Brazilian Real(R$)");
        assertThat(doc.cuisines()).hasSize(2);
    }

    @Test
    void mapsSummaryAndDetailSafelyWhenNestedFieldsAreNull() {
        RestaurantDocument doc = RestaurantDocument.create(
                "id-2", "Minimal Place", "1 Rd", "Gurgaon", null, null,
                "India", 1, null, null, null, null, null
        );

        RestaurantResponse summary = mapper.toResponse(doc, null);
        assertThat(summary.cuisines()).isEmpty();
        assertThat(summary.averageRating()).isZero();
        assertThat(summary.distanceKm()).isNull();

        RestaurantResponse withDistance = mapper.toResponse(doc, 2750.0);
        assertThat(withDistance.distanceKm()).isEqualTo(2.75);

        RestaurantDetailResponse detail = mapper.toDetail(doc);
        assertThat(detail.latitude()).isNull();
        assertThat(detail.longitude()).isNull();
        assertThat(detail.averageCostForTwo()).isNull();
        assertThat(detail.onlineDelivery()).isFalse();
        assertThat(detail.averageRating()).isZero();
    }
}
