package com.biteexpress.api.util;

import com.biteexpress.api.model.RestaurantDocument;

import java.text.Normalizer;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Shared text normalization, mojibake cleanup, regex escaping, coordinate sanity checks,
 * slugging, and tokenization helpers for ingestion, write paths, and index-backed queries.
 */
public final class RestaurantTextNormalizer {
    private static final Pattern DIACRITICS = Pattern.compile("\\p{InCombiningDiacriticalMarks}+");
    private static final Pattern NON_ALNUM = Pattern.compile("[^a-z0-9]+");
    private static final Pattern REGEX_META = Pattern.compile("([\\\\.*+?^$\\[\\](){}|])");

    // Known encoding artifacts present in the raw Kaggle Zomato CSV export (UTF-8 / MacRoman / Latin-1 mix).
    // Ordered with longer multi-character tokens applied before single-sequence replacements.
    private static final List<Map.Entry<String, String>> MOJIBAKE_REPLACEMENTS = List.of(
            Map.entry("Pounds(\u008c£)", "Pounds(£)"),
            Map.entry("Brasí_lia", "Brasília"),
            Map.entry("Sí£o Paulo", "São Paulo"),
            Map.entry("ÛÁstanbul", "Istanbul"),
            Map.entry("\u008c£", "£"),
            Map.entry("Û±", "ı"),
            Map.entry("\u0081ô", "ş"),
            Map.entry("í\u0088", "Ç"),
            Map.entry("Ûô", "ğ"),
            Map.entry("ÛÁ", "İ"),
            Map.entry("í\u0081", "Á"),
            Map.entry("í©", "é"),
            Map.entry("í£", "ã"),
            Map.entry("í§", "ç"),
            Map.entry("íç", "á"),
            Map.entry("íÇ", "ô"),
            Map.entry("íæ", "à"),
            Map.entry("í¢", "â"),
            Map.entry("í_", "í")
    );

    private static final Map<String, String> CURRENCY_ALIASES = Map.ofEntries(
            Map.entry("inr", "Indian Rupees(Rs.)"),
            Map.entry("rs", "Indian Rupees(Rs.)"),
            Map.entry("rs.", "Indian Rupees(Rs.)"),
            Map.entry("₹", "Indian Rupees(Rs.)"),
            Map.entry("rupees", "Indian Rupees(Rs.)"),
            Map.entry("indian rupees(rs.)", "Indian Rupees(Rs.)"),
            Map.entry("usd", "Dollar($)"),
            Map.entry("$", "Dollar($)"),
            Map.entry("dollar", "Dollar($)"),
            Map.entry("dollars", "Dollar($)"),
            Map.entry("dollar($)", "Dollar($)"),
            Map.entry("gbp", "Pounds(£)"),
            Map.entry("£", "Pounds(£)"),
            Map.entry("pound", "Pounds(£)"),
            Map.entry("pounds", "Pounds(£)"),
            Map.entry("pounds(£)", "Pounds(£)"),
            Map.entry("aed", "Emirati Diram(AED)"),
            Map.entry("emirati diram(aed)", "Emirati Diram(AED)"),
            Map.entry("brl", "Brazilian Real(R$)"),
            Map.entry("r$", "Brazilian Real(R$)"),
            Map.entry("brazilian real(r$)", "Brazilian Real(R$)"),
            Map.entry("nzd", "NewZealand($)"),
            Map.entry("zar", "Rand(R)"),
            Map.entry("try", "Turkish Lira(TL)"),
            Map.entry("tl", "Turkish Lira(TL)"),
            Map.entry("bwp", "Botswana Pula(P)"),
            Map.entry("idr", "Indonesian Rupiah(IDR)"),
            Map.entry("qar", "Qatari Rial(QR)"),
            Map.entry("lkr", "Sri Lankan Rupee(LKR)")
    );

    private RestaurantTextNormalizer() {}

    public static String repairCsvText(String raw) {
        if (raw == null) return null;
        String value = raw.trim();
        for (var entry : MOJIBAKE_REPLACEMENTS) {
            if (value.contains(entry.getKey())) {
                value = value.replace(entry.getKey(), entry.getValue());
            }
        }
        return value;
    }

    public static String normalizeForSearch(String value) {
        if (value == null || value.isBlank()) return "";
        String repaired = repairCsvText(value);
        String decomposed = Normalizer.normalize(repaired, Normalizer.Form.NFD);
        String ascii = DIACRITICS.matcher(decomposed).replaceAll("");
        return ascii.toLowerCase(Locale.ROOT)
                .replaceAll("\\s+", " ")
                .trim();
    }

    /**
     * Escapes regex metacharacters individually instead of wrapping in \Q...\E so MongoDB
     * can convert anchored ^prefix regexes into IXSCAN index bounds.
     */
    public static String escapeRegex(String literal) {
        if (literal == null || literal.isEmpty()) return "";
        return REGEX_META.matcher(literal).replaceAll("\\\\$1");
    }

    public static String normalizeCurrencyFilter(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String cleaned = repairCsvText(raw).trim();
        String mapped = CURRENCY_ALIASES.get(cleaned.toLowerCase(Locale.ROOT));
        return mapped != null ? mapped : cleaned;
    }

    /**
     * Validates finite WGS-84 coordinates, rejects (0,0) and single-zero placeholders,
     * and checks known country bounding boxes (e.g., India) for obvious corrupt test records.
     */
    public static CoordinateStatus evaluateCoordinates(Double latitude, Double longitude, Integer countryCode) {
        if (latitude == null || longitude == null) {
            return CoordinateStatus.MISSING;
        }
        if (!Double.isFinite(latitude) || !Double.isFinite(longitude)) {
            return CoordinateStatus.INVALID;
        }
        if (latitude == 0.0 || longitude == 0.0) {
            return CoordinateStatus.PLACEHOLDER_ZERO;
        }
        if (Math.abs(latitude) > 90.0 || Math.abs(longitude) > 180.0) {
            return CoordinateStatus.INVALID;
        }
        if (Integer.valueOf(1).equals(countryCode)
                && (latitude < 6.0 || latitude > 38.0 || longitude < 67.0 || longitude > 98.0)) {
            return CoordinateStatus.SUSPECT_OUT_OF_COUNTRY;
        }
        return CoordinateStatus.VALID;
    }

    public enum CoordinateStatus {
        VALID,
        MISSING,
        PLACEHOLDER_ZERO,
        INVALID,
        SUSPECT_OUT_OF_COUNTRY
    }

    public static String slug(String value) {
        String normalized = normalizeForSearch(value);
        if (normalized.isEmpty()) return "";
        return NON_ALNUM.matcher(normalized)
                .replaceAll("-")
                .replaceAll("^-|-$", "");
    }

    public static List<String> tokenize(String value) {
        String normalized = normalizeForSearch(value);
        if (normalized.isEmpty()) return List.of();
        return Arrays.stream(NON_ALNUM.split(normalized))
                .filter(token -> !token.isBlank())
                .distinct()
                .toList();
    }

    public static List<RestaurantDocument.CuisineRef> parseCuisineList(List<String> rawCuisines) {
        if (rawCuisines == null) return List.of();
        Map<String, RestaurantDocument.CuisineRef> unique = new LinkedHashMap<>();
        for (String item : rawCuisines) {
            if (item == null || item.isBlank()) continue;
            String cleaned = repairCsvText(item);
            String id = slug(cleaned);
            if (!id.isEmpty()) {
                unique.putIfAbsent(id, new RestaurantDocument.CuisineRef(id, cleaned));
            }
        }
        return List.copyOf(unique.values());
    }

    public static List<String> extractCuisineSlugs(List<RestaurantDocument.CuisineRef> cuisines) {
        if (cuisines == null) return List.of();
        return cuisines.stream()
                .map(RestaurantDocument.CuisineRef::id)
                .filter(id -> id != null && !id.isBlank())
                .distinct()
                .toList();
    }

    public static List<String> extractCuisineTokens(List<RestaurantDocument.CuisineRef> cuisines) {
        if (cuisines == null) return List.of();
        Set<String> tokens = new LinkedHashSet<>();
        for (RestaurantDocument.CuisineRef cuisine : cuisines) {
            if (cuisine.id() != null && !cuisine.id().isBlank()) {
                tokens.add(cuisine.id());
            }
            tokens.addAll(tokenize(cuisine.name()));
        }
        return List.copyOf(tokens);
    }

    public static List<String> buildSearchTokens(
            String name,
            String city,
            String locality,
            List<RestaurantDocument.CuisineRef> cuisines) {
        Set<String> tokens = new LinkedHashSet<>();
        tokens.addAll(tokenize(name));
        tokens.addAll(tokenize(city));
        tokens.addAll(tokenize(locality));
        if (cuisines != null) {
            for (RestaurantDocument.CuisineRef cuisine : cuisines) {
                tokens.addAll(tokenize(cuisine.name()));
            }
        }
        return List.copyOf(tokens);
    }
}
