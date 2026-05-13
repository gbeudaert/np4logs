package io.np4logs.dsl.ast;

import io.np4logs.dsl.ast.action.ActionDecl;
import io.np4logs.dsl.ast.header.HeaderDecl;
import io.np4logs.dsl.ast.pipeline.PipelineDecl;
import io.np4logs.dsl.ast.policy.PolicyDecl;
import io.np4logs.dsl.ast.register.RegisterDecl;
import io.np4logs.dsl.ast.sink.SinkRef;
import io.np4logs.dsl.ast.table.TableDecl;

import java.util.List;

/**
 * Nœud racine d'un programme DSL NP4Logs.
 * Ce type est utilisé à la fois comme AST (sortie de l'AstBuilder, avec positions source)
 * et comme IR (sortie de l'IrBuilder, listes réordonnées/optimisées, sans positions source).
 * La distinction est sémantique, pas structurelle — cf. DA-2 dans {@code 00-overview.md}.
 *
 * <p>Toute modification de ce contrat est un breaking change affectant tous les backends
 * compilateur (bytecode JVM, Sentinel, SecOps).
 */
public record NP4LogsProgram(
    ProgramMeta meta,
    List<ImportDecl> imports,
    List<HeaderDecl> headers,
    List<RegisterDecl> registers,
    List<PolicyDecl> policies,
    List<TableDecl> tables,
    List<ActionDecl> actions,
    List<PipelineDecl> pipelines,
    List<SinkRef> sinks
) {

    public NP4LogsProgram {
        imports   = List.copyOf(imports);
        headers   = List.copyOf(headers);
        registers = List.copyOf(registers);
        policies  = List.copyOf(policies);
        tables    = List.copyOf(tables);
        actions   = List.copyOf(actions);
        pipelines = List.copyOf(pipelines);
        sinks     = List.copyOf(sinks);
    }

    /** Programme vide, utilisable comme point de départ pour les builders. */
    public static NP4LogsProgram empty(ProgramMeta meta) {
        return new NP4LogsProgram(
            meta,
            List.of(), List.of(), List.of(), List.of(),
            List.of(), List.of(), List.of(), List.of()
        );
    }
}
