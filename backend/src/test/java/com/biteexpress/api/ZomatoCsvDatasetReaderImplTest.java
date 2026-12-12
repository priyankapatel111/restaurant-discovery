package com.biteexpress.api;

import com.biteexpress.api.ingestion.impl.ZomatoCsvDatasetReaderImpl;
import com.biteexpress.api.model.RestaurantDocument;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ZomatoCsvDatasetReaderImplTest {
    @Test
    void parsesCsvRowsRepairsMojibakeAndFlagsAnomalies() throws Exception {
        String csv = """
                Restaurant ID,Restaurant Name,Country Code,City,Address,Locality,Locality Verbose,Longitude,Latitude,Cuisines,Average Cost for two,Currency,Has Table booking,Has Online delivery,Is delivering now,Switch to order menu,Price range,Aggregate rating,Rating color,Rating text,Votes
                1001,London Tea,215,London,1 High St,Soho,"Soho, London",-0.13,51.51,"British, Cafe",35,Pounds(\u008c£),Yes,No,No,No,2,4.3,Green,Very Good,120
                1002,Manila Grill,162,Makati,2 Ayala Ave,CBD,"CBD, Makati",0.0,0.0,,0,Botswana Pula(P),No,No,No,No,1,0.0,White,Not rated,0
                1003,Corrupt India,1,New Delhi,3 CP,CP,"CP, New Delhi",35.0,34.0,North Indian,800,Indian Rupees(Rs.),No,Yes,Yes,No,2,4.1,Green,Good,50
                """;
        var resource = new ByteArrayResource(csv.getBytes(StandardCharsets.ISO_8859_1));
        var reader = new ZomatoCsvDatasetReaderImpl(resource);

        List<RestaurantDocument> docs = new ArrayList<>();
        long count = reader.readRestaurants("biteexpress", docs::add);

        assertThat(count).isEqualTo(3L);
        assertThat(docs).hasSize(3);

        RestaurantDocument london = docs.get(0);
        assertThat(london.country()).isEqualTo("United Kingdom");
        assertThat(london.pricing().currency()).isEqualTo("Pounds(£)");
        assertThat(london.pricing().averageCostForTwo()).isEqualTo(35);
        assertThat(london.operations().tableBooking()).isTrue();
        assertThat(london.location()).isNotNull();

        RestaurantDocument manila = docs.get(1);
        assertThat(manila.country()).isEqualTo("Philippines");
        assertThat(manila.location()).isNull();
        assertThat(manila.pricing().averageCostForTwo()).isNull();
        assertThat(manila.cuisines()).isEmpty();
        assertThat(manila.dataQualityFlags())
                .containsExactlyInAnyOrder("MISSING_LOCATION", "MISSING_CUISINES", "UNKNOWN_COST", "UNRATED");

        RestaurantDocument corruptIndia = docs.get(2);
        assertThat(corruptIndia.location()).isNull();
        assertThat(corruptIndia.dataQualityFlags()).containsExactly("SUSPECT_COORDINATES");
    }
}
