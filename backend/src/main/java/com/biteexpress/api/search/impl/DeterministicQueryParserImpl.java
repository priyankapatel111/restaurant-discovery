package com.biteexpress.api.search.impl;

import com.biteexpress.api.search.NaturalLanguageQueryParser;
import com.biteexpress.api.service.NaturalLanguageSearchService.ParsedQuery;
import com.biteexpress.api.util.RestaurantTextNormalizer;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
@Order(2)
public class DeterministicQueryParserImpl implements NaturalLanguageQueryParser {
    private static final Pattern CITY = Pattern.compile(
            "\\bin\\s+([A-Za-z0-9][A-Za-z0-9 .'-]*?)(?=\\s+(?:with|under|below|less|upto|up|within|for|serves|serving|rated|rating|costing|that|near|around)\\b|$)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern PRICE = Pattern.compile(
            "(?:under|below|less\\s+than|upto|up\\s+to|within)\\s*(?:rs\\.?|inr|₹|r\\$|usd|gbp|aed|brl|\\$|£)?\\s*([0-9][0-9,]*)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern INR_MARKER = Pattern.compile(
            "(?:\\brs\\.?\\b|\\binr\\b|₹|\\brupees?\\b)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern USD_MARKER = Pattern.compile(
            "(?:\\busd\\b|\\bdollars?\\b|(?<!R)\\$)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern GBP_MARKER = Pattern.compile(
            "(?:\\bgbp\\b|\\bpounds?\\b|£)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern AED_MARKER = Pattern.compile(
            "\\baed\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern BRL_MARKER = Pattern.compile(
            "(?:\\bbrl\\b|R\\$)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern RATING = Pattern.compile(
            "(?:(?:rating|rated)\\s*(?:above|over|at\\s+least|>=|>)?\\s*([0-5](?:\\.[0-9])?)\\+?|(?:above|over|>=|>)\\s*([0-5](?:\\.[0-9])?)\\s*(?:stars?|rating)|([0-5](?:\\.[0-9])?)\\s*\\+\\s*(?:stars?|rating))",
            Pattern.CASE_INSENSITIVE);

    private static final Set<String> STOP_PHRASES = Set.of(
            "best restaurants", "restaurants", "restaurant", "nearest place", "nearest restaurant",
            "place that serves", "restaurants that serve", "serves", "serving", "food", "places", "place"
    );

    @Override
    public boolean isEnabled() {
        return true;
    }

    @Override
    public boolean isCacheable() {
        return false;
    }

    @Override
    public Optional<ParsedQuery> parse(String query) {
        return Optional.of(parseDeterministic(query));
    }

    public ParsedQuery parseDeterministic(String query) {
        String normalized = query.toLowerCase(Locale.ROOT);

        String city = extractCity(query);
        Integer maxCost = extractPrice(query);
        Double minRating = extractRating(query);
        String cuisine = extractFoodPhrase(query, city, maxCost, minRating);

        boolean nearest = normalized.contains("nearest")
                || normalized.contains("closest")
                || normalized.contains("nearby")
                || normalized.contains("near me")
                || normalized.contains("around me")
                || normalized.contains("close by");
        boolean cheapest = normalized.contains("cheapest")
                || normalized.contains("cheap")
                || normalized.contains("inexpensive")
                || normalized.contains("budget")
                || normalized.contains("affordable")
                || normalized.contains("pocket friendly")
                || normalized.contains("pocket-friendly");
        String currency = extractCurrency(query, maxCost != null || cheapest);

        String sort;
        String order;
        if (nearest) {
            sort = "distance";
            order = "asc";
        } else if (cheapest) {
            sort = "cost";
            order = "asc";
        } else {
            sort = "rating";
            order = "desc";
        }

        return new ParsedQuery(city, cuisine, minRating, maxCost, currency, sort, order);
    }

    private String extractCity(String query) {
        Matcher matcher = CITY.matcher(query);
        if (!matcher.find()) {
            return null;
        }
        return matcher.group(1).trim();
    }

    private Integer extractPrice(String query) {
        Matcher matcher = PRICE.matcher(query);
        if (!matcher.find()) {
            return null;
        }
        int parsed = Integer.parseInt(matcher.group(1).replace(",", ""));
        return parsed > 0 ? parsed : null;
    }

    private String extractCurrency(String query, boolean costRelated) {
        if (!costRelated) {
            return null;
        }
        if (INR_MARKER.matcher(query).find()) {
            return RestaurantTextNormalizer.normalizeCurrencyFilter("INR");
        }
        if (BRL_MARKER.matcher(query).find()) {
            return RestaurantTextNormalizer.normalizeCurrencyFilter("BRL");
        }
        if (USD_MARKER.matcher(query).find()) {
            return RestaurantTextNormalizer.normalizeCurrencyFilter("USD");
        }
        if (GBP_MARKER.matcher(query).find()) {
            return RestaurantTextNormalizer.normalizeCurrencyFilter("GBP");
        }
        if (AED_MARKER.matcher(query).find()) {
            return RestaurantTextNormalizer.normalizeCurrencyFilter("AED");
        }
        return null;
    }

    private Double extractRating(String query) {
        Matcher matcher = RATING.matcher(query);
        if (!matcher.find()) {
            return null;
        }
        for (int group = 1; group <= 3; group++) {
            String value = matcher.group(group);
            if (value != null) {
                return Double.parseDouble(value);
            }
        }
        return null;
    }

    private String extractFoodPhrase(String query, String city, Integer maxCost, Double minRating) {
        String candidate = query;
        if (city != null) {
            candidate = candidate.replaceFirst("(?i)\\bin\\s+" + Pattern.quote(city), " ");
        }
        if (maxCost != null) {
            candidate = PRICE.matcher(candidate).replaceFirst(" ");
        }
        if (minRating != null) {
            candidate = RATING.matcher(candidate).replaceFirst(" ");
        }
        candidate = candidate.replaceAll(
                "(?i)\\b(best|top|good|great|nice|famous|popular|authentic|highest|cheapest|cheap|inexpensive|budget|affordable|pocket|friendly|rated|rating|above|over|least|stars?|restaurants?|nearest|closest|nearby|near|around|close|by|me|places?|that|serves?|serving|with|food|dishes?|meals?|options?|eat|dine|find|show|looking|want|some|any|for|two|people|and|or|to|the|a|an)\\b",
                " ");
        candidate = candidate.replaceAll("(?i)\\b(?:rs\\.?|inr|rupees?|usd|dollars?|gbp|pounds?|aed|brl)\\b", " ");
        candidate = candidate.replaceAll("[^A-Za-z& -]", " ").replaceAll("\\s+", " ").trim();
        if (candidate.isBlank()) {
            return null;
        }
        if (STOP_PHRASES.contains(candidate.toLowerCase(Locale.ROOT))) {
            return null;
        }
        return candidate;
    }
}
