package io.np4logs.importer.sigma.model;

import java.util.List;
import java.util.Map;

/**
 * Bloc {@code detection} d'une règle Sigma.
 * {@code selections} : map nom → liste de SigmaFieldMatch (AND implicite entre champs d'une sélection).
 * {@code conditions} : liste d'expressions booléennes parsées.
 */
public record SigmaDetection(
    Map<String, List<SigmaFieldMatch>> selections,
    List<SigmaCondition> conditions
) {

    public SigmaDetection {
        selections = Map.copyOf(selections);
        conditions = List.copyOf(conditions);
    }
}
