package io.np4logs.dsl.ast.header;

import io.np4logs.dsl.ast.common.SourcePosition;

import java.util.List;
import java.util.Optional;

/**
 * Déclaration d'un header DSL, équivalent d'un schéma typé de log entrant.
 * Un header peut étendre un schéma parent ({@code extendsSchema}) et en hériter
 * des champs via {@code useFields}.
 */
public record HeaderDecl(
    String name,
    Optional<String> extendsSchema,
    List<String> useFields,
    List<FieldDecl> fields,
    SourcePosition position
) {

    public HeaderDecl {
        useFields = List.copyOf(useFields);
        fields    = List.copyOf(fields);
    }
}
