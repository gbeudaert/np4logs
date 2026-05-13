package io.np4logs.dsl.ast.pipeline;

import io.np4logs.dsl.ast.common.DslDuration;
import io.np4logs.dsl.ast.common.SourcePosition;

import java.util.List;

/**
 * Statement dans le corps d'un pipeline DSL.
 * <ul>
 *   <li>{@link Apply} — applique une table match-action.</li>
 *   <li>{@link Sequence} — détection de motif temporel CEP.</li>
 *   <li>{@link If} — branchement conditionnel.</li>
 * </ul>
 */
public sealed interface PipelineStmt permits
    PipelineStmt.Apply,
    PipelineStmt.Sequence,
    PipelineStmt.If {

    record Apply(String tableName, SourcePosition pos) implements PipelineStmt {}

    record Sequence(
        SequencePattern pattern,
        DslDuration within,
        String byExpr,
        String actionName,
        List<String> actionArgs,
        SourcePosition pos
    ) implements PipelineStmt {
        public Sequence { actionArgs = List.copyOf(actionArgs); }
    }

    record If(
        String condition,
        List<PipelineStmt> thenBranch,
        List<PipelineStmt> elseBranch,
        SourcePosition pos
    ) implements PipelineStmt {
        public If {
            thenBranch = List.copyOf(thenBranch);
            elseBranch = List.copyOf(elseBranch);
        }
    }
}
