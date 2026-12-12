package com.biteexpress.api.service.impl;

import com.biteexpress.api.search.NaturalLanguageQueryParser;
import com.biteexpress.api.service.NaturalLanguageSearchService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.locks.ReentrantLock;

@Service
public class NaturalLanguageSearchServiceImpl implements NaturalLanguageSearchService {
    private static final int MAX_CACHE_ENTRIES = 256;

    private final List<NaturalLanguageQueryParser> parsers;
    private final ReentrantLock cacheLock = new ReentrantLock();
    private final Map<String, ParsedQuery> aiParseCache = new LinkedHashMap<>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, ParsedQuery> eldest) {
            return size() > MAX_CACHE_ENTRIES;
        }
    };

    @Autowired
    public NaturalLanguageSearchServiceImpl(List<NaturalLanguageQueryParser> parsers) {
        this.parsers = parsers == null ? List.of() : List.copyOf(parsers);
    }

    @Override
    public ParsedQuery parse(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("Query parameter 'q' must not be blank");
        }
        String query = raw.trim();
        String cacheKey = query.toLowerCase(Locale.ROOT);

        boolean hasEnabledCacheableParser = parsers.stream()
                .anyMatch(parser -> parser.isEnabled() && parser.isCacheable());
        if (hasEnabledCacheableParser) {
            ParsedQuery cached = getCached(cacheKey);
            if (cached != null) {
                return cached;
            }
        }

        for (NaturalLanguageQueryParser parser : parsers) {
            if (!parser.isEnabled()) {
                continue;
            }
            Optional<ParsedQuery> parsed = parser.parse(query);
            if (parsed.isPresent()) {
                ParsedQuery result = parsed.get();
                if (parser.isCacheable()) {
                    putCached(cacheKey, result);
                }
                return result;
            }
        }

        throw new IllegalStateException("No natural-language query parser succeeded for query");
    }

    private ParsedQuery getCached(String cacheKey) {
        cacheLock.lock();
        try {
            return aiParseCache.get(cacheKey);
        } finally {
            cacheLock.unlock();
        }
    }

    private void putCached(String cacheKey, ParsedQuery value) {
        cacheLock.lock();
        try {
            aiParseCache.put(cacheKey, value);
        } finally {
            cacheLock.unlock();
        }
    }
}
