package io.np4logs.importer.sigma.model;

import java.util.List;
import java.util.Optional;

/**
 * Correspondance sur un champ dans une sélection Sigma.
 * {@code modifier} est le suffixe après {@code |} (ex. "startswith", "contains", "re").
 * {@code values} est la liste de valeurs acceptées pour ce champ.
 */
public record SigmaFieldMatch(
    String fieldName,
    Optional<String> modifier,
    List<Object> values
) {

    public SigmaFieldMatch {
        values = List.copyOf(values);
    }
}
