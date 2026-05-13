package io.np4logs.dsl.ast.pipeline;

import io.np4logs.dsl.ast.common.SourcePosition;

import java.util.List;

/**
 * Déclaration d'un pipeline DSL : ordonnancement des tables match-action
 * appliquées à un type de log entrant.
 */
public record PipelineDecl(
    String name,
    String inputHeader,
    String inputAlias,
    List<PipelineStmt> body,
    SourcePosition position
) {

    public PipelineDecl {
        body = List.copyOf(body);
    }
}
