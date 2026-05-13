package io.np4logs.importer.sigma.model;

import java.util.List;
import java.util.Map;

/**
 * Corrélation Sigma v2 (support partiel en Phase 1 — skeleton uniquement).
 * {@code type} est le type de corrélation (ex. "event_count", "value_count").
 */
public record SigmaCorrelation(
    String type,
    List<String> rules,
    List<String> groupBy,
    String timespan,
    Map<String, Object> condition
) {

    public SigmaCorrelation {
        rules     = List.copyOf(rules);
        groupBy   = List.copyOf(groupBy);
        condition = Map.copyOf(condition);
    }
}
