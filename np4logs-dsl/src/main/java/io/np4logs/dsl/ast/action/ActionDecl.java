package io.np4logs.dsl.ast.action;

import io.np4logs.dsl.ast.action.stmt.Stmt;
import io.np4logs.dsl.ast.common.SourcePosition;

import java.util.List;

/** Déclaration d'une action DSL : un identifiant, une liste de paramètres et un corps de statements. */
public record ActionDecl(
    String name,
    List<ParamDecl> params,
    List<Stmt> body,
    SourcePosition position
) {

    public ActionDecl {
        params = List.copyOf(params);
        body   = List.copyOf(body);
    }
}
