package com.biteexpress.api.search.impl;

import com.biteexpress.api.search.NaturalLanguageQueryParser;
import com.biteexpress.api.service.NaturalLanguageSearchService.ParsedQuery;
import com.biteexpress.api.util.RestaurantTextNormalizer;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

@Component
@Order(1)
public class GeminiQueryParserImpl implements NaturalLanguageQueryParser {
    private static final Logger log = LoggerFactory.getLogger(GeminiQueryParserImpl.class);
    private static final String INTERACTIONS_URL = "https://generativelanguage.googleapis.com/v1/interactions";
    private static final String DEFAULT_MODEL = "gemini-4-hydrogen";
    private static final Set<String> VALID_SORTS = Set.of("rating", "distance", "cost", "name", "city", "cuisines");
    private static final Set<String> VALID_ORDERS = Set.of("asc", "desc");
    private static final String SYSTEM_INSTRUCTION =
            "Extract structured restaurant search filters from the user query. "
                    + "Use sort='distance', order='asc' for nearest/closest/nearby queries; "
                    + "sort='cost', order='asc' for cheapest/cheap/budget/affordable queries; "
                    + "otherwise default to sort='rating', order='desc'.";

    private static final Map<String, Object> RESPONSE_SCHEMA = buildResponseSchema();

    private final String geminiApiKey;
    private final String geminiModel;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public GeminiQueryParserImpl(
            @Value("${app.gemini.api-key:}") String geminiApiKey,
            @Value("${app.gemini.model:" + DEFAULT_MODEL + "}") String geminiModel,
            ObjectMapper objectMapper,
            HttpClient geminiHttpClient) {
        this.geminiApiKey = geminiApiKey == null ? "" : geminiApiKey.trim();
        this.geminiModel = (geminiModel == null || geminiModel.isBlank()) ? DEFAULT_MODEL : geminiModel.trim();
        this.objectMapper = objectMapper;
        this.httpClient = geminiHttpClient;
    }

    @Override
    public boolean isEnabled() {
        return !geminiApiKey.isEmpty();
    }

    @Override
    public boolean isCacheable() {
        return true;
    }

    @Override
    public Optional<ParsedQuery> parse(String query) {
        if (!isEnabled()) {
            return Optional.empty();
        }
        try {
            return Optional.ofNullable(invokeGeminiInteractions(query));
        } catch (Exception ex) {
            log.warn("Gemini NL query parsing failed, falling back to next parser: {}", ex.getMessage());
            return Optional.empty();
        }
    }

    private ParsedQuery invokeGeminiInteractions(String query) throws Exception {
        Map<String, Object> payload = Map.of(
                "model", geminiModel,
                "system_instruction", SYSTEM_INSTRUCTION,
                "input", query,
                "store", false,
                "response_format", Map.of(
                        "type", "text",
                        "mime_type", "application/json",
                        "schema", RESPONSE_SCHEMA
                )
        );

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(INTERACTIONS_URL))
                .timeout(Duration.ofSeconds(4))
                .header("Content-Type", "application/json")
                .header("x-goog-api-key", geminiApiKey)
                .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(payload)))
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IllegalStateException("Gemini API returned HTTP " + response.statusCode());
        }

        JsonNode root = objectMapper.readTree(response.body());
        String outputText = extractOutputText(root);
        if (outputText == null || outputText.isBlank()) {
            return null;
        }

        JsonNode parsedJson = objectMapper.readTree(outputText);
        String city = textOrNull(parsedJson.get("city"));
        String cuisine = textOrNull(parsedJson.get("cuisine"));
        Double minRating = numberOrNull(parsedJson.get("minRating"));
        if (minRating != null && (minRating < 0.0 || minRating > 5.0)) {
            minRating = null;
        }
        Integer maxCost = intOrNull(parsedJson.get("maxCostForTwo"));
        if (maxCost != null && maxCost <= 0) {
            maxCost = null;
        }
        String currency = RestaurantTextNormalizer.normalizeCurrencyFilter(textOrNull(parsedJson.get("currency")));
        String sort = normalizeEnum(textOrNull(parsedJson.get("sort")), VALID_SORTS, "rating");
        String order = normalizeEnum(textOrNull(parsedJson.get("order")), VALID_ORDERS, "desc");

        return new ParsedQuery(city, cuisine, minRating, maxCost, currency, sort, order);
    }

    String extractOutputText(JsonNode root) {
        JsonNode steps = root.get("steps");
        if (steps == null || !steps.isArray()) {
            return null;
        }
        for (int i = steps.size() - 1; i >= 0; i--) {
            JsonNode step = steps.get(i);
            if ("model_output".equals(step.path("type").asText())) {
                JsonNode content = step.get("content");
                if (content != null && content.isArray()) {
                    for (JsonNode part : content) {
                        if ("text".equals(part.path("type").asText()) && part.hasNonNull("text")) {
                            return part.get("text").asText();
                        }
                    }
                }
            }
        }
        return null;
    }

    private static Map<String, Object> buildResponseSchema() {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("city", Map.of("type", List.of("string", "null"), "description", "City name if mentioned, else null"));
        properties.put("cuisine", Map.of("type", List.of("string", "null"), "description", "Cuisine, dish, or restaurant name keyword if mentioned, else null"));
        properties.put("minRating", Map.of("type", List.of("number", "null"), "description", "Minimum rating between 0 and 5 if mentioned, else null"));
        properties.put("maxCostForTwo", Map.of("type", List.of("integer", "null"), "description", "Maximum cost for two if mentioned, else null"));
        properties.put("currency", Map.of("type", List.of("string", "null"), "description", "Currency code/symbol if explicitly mentioned (e.g. INR, USD), else null"));
        properties.put("sort", Map.of("type", "string", "enum", List.of("rating", "distance", "cost", "name", "city", "cuisines")));
        properties.put("order", Map.of("type", "string", "enum", List.of("asc", "desc")));
        return Map.of(
                "type", "object",
                "properties", properties,
                "required", List.of("sort", "order")
        );
    }

    private String normalizeEnum(String value, Set<String> allowed, String fallback) {
        if (value == null) {
            return fallback;
        }
        String lowered = value.toLowerCase(Locale.ROOT);
        return allowed.contains(lowered) ? lowered : fallback;
    }

    private String textOrNull(JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        String value = node.asText().trim();
        return value.isEmpty() ? null : value;
    }

    private Double numberOrNull(JsonNode node) {
        return (node != null && node.isNumber()) ? node.asDouble() : null;
    }

    private Integer intOrNull(JsonNode node) {
        return (node != null && node.isNumber()) ? node.asInt() : null;
    }
}
