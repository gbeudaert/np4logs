package io.np4logs.dsl.ast.header;

import io.np4logs.dsl.ast.common.SourcePosition;

/**
 * Déclaration d'un champ dans un {@link HeaderDecl}.
 * Les champs marqués {@code isPii} ne doivent jamais apparaître dans les logs internes.
 */
public record FieldDecl(
    String name,
    FieldType type,
    boolean isPii,
    SourcePosition position
) {}
