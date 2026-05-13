package io.np4logs.dsl.ast.table;

import io.np4logs.dsl.ast.common.DslDuration;
import io.np4logs.dsl.ast.common.SourcePosition;

import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * Déclaration d'une table match-action DSL, équivalent d'une flow table OpenFlow.
 * La priorité est explicite ; les timeouts sont optionnels.
 */
public record TableDecl(
    String name,
    OptionalInt priority,
    Optional<DslDuration> idleTimeout,
    Optional<DslDuration> hardTimeout,
    List<MatchSpec> keys,
    List<ActionRef> actions,
    TableMissAction tableMiss,
    SourcePosition position
) {

    public TableDecl {
        keys    = List.copyOf(keys);
        actions = List.copyOf(actions);
    }
}
