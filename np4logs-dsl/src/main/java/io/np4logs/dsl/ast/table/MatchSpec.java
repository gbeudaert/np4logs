package io.np4logs.dsl.ast.table;

import io.np4logs.core.field.FieldPath;
import io.np4logs.dsl.ast.common.SourcePosition;

/** Spécification d'une clé de match dans une table : chemin de champ + type de correspondance. */
public record MatchSpec(
    FieldPath fieldPath,
    MatchKind kind,
    SourcePosition position
) {}
