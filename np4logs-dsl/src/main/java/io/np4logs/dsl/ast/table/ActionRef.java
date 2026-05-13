package io.np4logs.dsl.ast.table;

import io.np4logs.dsl.ast.common.SourcePosition;

import java.util.List;

/** Référence à une action dans une table, avec ses arguments d'appel. */
public record ActionRef(
    String actionName,
    List<String> args,
    SourcePosition position
) {

    public ActionRef {
        args = List.copyOf(args);
    }
}
