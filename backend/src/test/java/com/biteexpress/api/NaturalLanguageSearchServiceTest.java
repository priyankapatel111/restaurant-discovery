package com.biteexpress.api;

import com.biteexpress.api.search.impl.DeterministicQueryParserImpl;
import com.biteexpress.api.search.impl.GeminiQueryParserImpl;
import com.biteexpress.api.service.NaturalLanguageSearchService;
import com.biteexpress.api.service.impl.NaturalLanguageSearchServiceImpl;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.Flow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class NaturalLanguageSearchServiceTest {
    private final NaturalLanguageSearchService service =
            new NaturalLanguageSearchServiceImpl(List.of(new DeterministicQueryParserImpl()));

    @Test
    void parsesCityCuisineAndBest() {
        var result = service.parse("Best restaurants in Gurgaon with South Indian Food");
        assertThat(result.city()).isEqualTo("Gurgaon");
        assertThat(result.cuisine()).containsIgnoringCase("South Indian");
        assertThat(result.sort()).isEqualTo("rating");
        assertThat(result.order()).isEqualTo("desc");
    }

    @Test
    void parsesPriceAndCurrency() {
        var result = service.parse("Restaurants in Gurgaon under Rs. 1000 for two");
        assertThat(result.city()).isEqualTo("Gurgaon");
        assertThat(result.maxCostForTwo()).isEqualTo(1000);
        assertThat(result.currency()).isEqualTo("Indian Rupees(Rs.)");
        assertThat(result.cuisine()).isNull();
    }

    @Test
    void parsesNearestCuisine() {
        var result = service.parse("Nearest place that serves Vada Pav");
        assertThat(result.cuisine()).containsIgnoringCase("Vada Pav");
        assertThat(result.sort()).isEqualTo("distance");
        assertThat(result.order()).isEqualTo("asc");
    }

    @Test
    void parsesRatingWithoutPollutingCuisine() {
        var result = service.parse("Best restaurants in Gurgaon rated above 4.0 with South Indian food");
        assertThat(result.city()).isEqualTo("Gurgaon");
        assertThat(result.minRating()).isEqualTo(4.0);
        assertThat(result.cuisine()).isEqualToIgnoringCase("South Indian");
        assertThat(result.sort()).isEqualTo("rating");
        assertThat(result.order()).isEqualTo("desc");
    }

    @Test
    void parsesCheapestAndAdhocPhrasesCleanly() {
        var cheapest = service.parse("Cheapest North Indian restaurants in New Delhi");
        assertThat(cheapest.city()).isEqualTo("New Delhi");
        assertThat(cheapest.cuisine()).isEqualToIgnoringCase("North Indian");
        assertThat(cheapest.sort()).isEqualTo("cost");
        assertThat(cheapest.order()).isEqualTo("asc");

        var goodChinese = service.parse("Good Chinese restaurants in Gurgaon");
        assertThat(goodChinese.city()).isEqualTo("Gurgaon");
        assertThat(goodChinese.cuisine()).isEqualToIgnoringCase("Chinese");

        var cheapDosa = service.parse("Cheap South Indian food in Sector 14 under 500");
        assertThat(cheapDosa.city()).isEqualTo("Sector 14");
        assertThat(cheapDosa.maxCostForTwo()).isEqualTo(500);
        assertThat(cheapDosa.cuisine()).isEqualToIgnoringCase("South Indian");
        assertThat(cheapDosa.sort()).isEqualTo("cost");

        var usdQuery = service.parse("Restaurants in New York under $40");
        assertThat(usdQuery.city()).isEqualTo("New York");
        assertThat(usdQuery.maxCostForTwo()).isEqualTo(40);
        assertThat(usdQuery.currency()).isEqualTo("Dollar($)");

        var gbpQuery = service.parse("Restaurants in London under £35");
        assertThat(gbpQuery.city()).isEqualTo("London");
        assertThat(gbpQuery.maxCostForTwo()).isEqualTo(35);
        assertThat(gbpQuery.currency()).isEqualTo("Pounds(£)");
    }

    @Test
    @SuppressWarnings("unchecked")
    void geminiInteractionsPathParsesStructuredResponseCachesAndFallsBackOnError() throws Exception {
        HttpClient mockHttp = mock(HttpClient.class);
        HttpResponse<String> okResponse = mock(HttpResponse.class);
        when(okResponse.statusCode()).thenReturn(200);
        when(okResponse.body()).thenReturn("""
                {
                  "id": "int_123",
                  "status": "completed",
                  "steps": [
                    {
                      "type": "model_output",
                      "content": [
                        {
                          "type": "text",
                          "text": "{\\"city\\":\\"Gurgaon\\",\\"cuisine\\":\\"South Indian\\",\\"minRating\\":4.2,\\"maxCostForTwo\\":1000,\\"currency\\":\\"INR\\",\\"sort\\":\\"rating\\",\\"order\\":\\"desc\\"}"
                        }
                      ]
                    }
                  ]
                }
                """);
        when(mockHttp.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
                .thenReturn(okResponse);

        ObjectMapper mapper = new ObjectMapper();
        var geminiParser = new GeminiQueryParserImpl("test-api-key", "gemini-4-hydrogen", mapper, mockHttp);
        var geminiService = new NaturalLanguageSearchServiceImpl(
                List.of(geminiParser, new DeterministicQueryParserImpl()));

        var first = geminiService.parse("Best South Indian food in Gurgaon rated 4.2+ under Rs 1000");
        var second = geminiService.parse("Best South Indian food in Gurgaon rated 4.2+ under Rs 1000");

        assertThat(first.city()).isEqualTo("Gurgaon");
        assertThat(first.cuisine()).isEqualTo("South Indian");
        assertThat(first.minRating()).isEqualTo(4.2);
        assertThat(first.maxCostForTwo()).isEqualTo(1000);
        assertThat(first.currency()).isEqualTo("Indian Rupees(Rs.)");
        assertThat(second).isEqualTo(first);

        ArgumentCaptor<HttpRequest> requestCaptor = ArgumentCaptor.forClass(HttpRequest.class);
        verify(mockHttp, times(1)).send(requestCaptor.capture(), any(HttpResponse.BodyHandler.class));
        JsonNode sentBody = mapper.readTree(readBody(requestCaptor.getValue()));
        assertThat(sentBody.get("model").asText()).isEqualTo("gemini-4-hydrogen");
        assertThat(sentBody.get("store").asBoolean()).isFalse();
        assertThat(sentBody.get("system_instruction").asText()).contains("structured restaurant search filters");
        assertThat(sentBody.get("input").asText()).isEqualTo("Best South Indian food in Gurgaon rated 4.2+ under Rs 1000");

        // Verify graceful fallback to deterministic parser when Gemini fails
        HttpResponse<String> errResponse = mock(HttpResponse.class);
        when(errResponse.statusCode()).thenReturn(503);
        when(mockHttp.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
                .thenReturn(errResponse);

        var fallback = geminiService.parse("Nearest place that serves Vada Pav");
        assertThat(fallback.cuisine()).isEqualToIgnoringCase("Vada Pav");
        assertThat(fallback.sort()).isEqualTo("distance");
    }

    @Test
    @SuppressWarnings("unchecked")
    void geminiSanitizesOutOfRangeValuesAndFallsBackOnMalformedJson() throws Exception {
        HttpClient mockHttp = mock(HttpClient.class);
        HttpResponse<String> outOfRangeResp = mock(HttpResponse.class);
        when(outOfRangeResp.statusCode()).thenReturn(200);
        when(outOfRangeResp.body()).thenReturn("""
                {
                  "steps": [{
                    "type": "model_output",
                    "content": [{
                      "type": "text",
                      "text": "{\\"city\\":\\"Gurgaon\\",\\"minRating\\":9.5,\\"maxCostForTwo\\":-10,\\"sort\\":\\"bogus\\",\\"order\\":\\"sideways\\"}"
                    }]
                  }]
                }
                """);
        when(mockHttp.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
                .thenReturn(outOfRangeResp);

        var geminiParser = new GeminiQueryParserImpl("test-api-key", "gemini-4-hydrogen", new ObjectMapper(), mockHttp);
        var sanitized = geminiParser.parse("Restaurants in Gurgaon").orElseThrow();
        assertThat(sanitized.minRating()).isNull();
        assertThat(sanitized.maxCostForTwo()).isNull();
        assertThat(sanitized.sort()).isEqualTo("rating");
        assertThat(sanitized.order()).isEqualTo("desc");

        HttpResponse<String> malformedResp = mock(HttpResponse.class);
        when(malformedResp.statusCode()).thenReturn(200);
        when(malformedResp.body()).thenReturn("{\"steps\":[{\"type\":\"model_output\",\"content\":[{\"type\":\"text\",\"text\":\"not-json\"}]}]}");
        when(mockHttp.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
                .thenReturn(malformedResp);

        assertThat(geminiParser.parse("Restaurants in Gurgaon")).isEmpty();
    }

    @Test
    void rejectsBlankQuery() {
        assertThatThrownBy(() -> service.parse("   "))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.parse(null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private String readBody(HttpRequest request) {
        StringBuilder sb = new StringBuilder();
        request.bodyPublisher().orElseThrow().subscribe(new Flow.Subscriber<>() {
            @Override
            public void onSubscribe(Flow.Subscription subscription) {
                subscription.request(Long.MAX_VALUE);
            }

            @Override
            public void onNext(ByteBuffer item) {
                sb.append(StandardCharsets.UTF_8.decode(item));
            }

            @Override
            public void onError(Throwable throwable) {}

            @Override
            public void onComplete() {}
        });
        return sb.toString();
    }
}
