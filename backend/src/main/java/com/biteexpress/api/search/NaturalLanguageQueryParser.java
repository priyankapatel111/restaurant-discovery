package com.biteexpress.api.search;

import com.biteexpress.api.service.NaturalLanguageSearchService.ParsedQuery;

import java.util.Optional;

public interface NaturalLanguageQueryParser {
    boolean isEnabled();

    boolean isCacheable();

    Optional<ParsedQuery> parse(String query);
}
