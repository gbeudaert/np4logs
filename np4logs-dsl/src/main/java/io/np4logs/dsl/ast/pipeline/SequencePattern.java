package io.np4logs.dsl.ast.pipeline;

import java.util.List;

/**
 * Motif temporel d'une séquence CEP : liste ordonnée de conditions booléennes DSL.
 * Ex. {@code ["activity_id == FAIL", "activity_id == SUCCESS"]}.
 */
public record SequencePattern(List<String> conditions) {

    public SequencePattern {
        if (conditions == null || conditions.isEmpty()) {
            throw new IllegalArgumentException("SequencePattern must have at least one condition");
        }
        conditions = List.copyOf(conditions);
    }
}
