package io.np4logs.dsl.ast.common;

/**
 * Position dans le source DSL d'un nœud AST.
 * {@code UNKNOWN} est utilisé par l'IR (produit par l'IrBuilder en Phase 2)
 * qui n'a pas de position source.
 */
public record SourcePosition(int line, int col, int endLine, int endCol) {

    public static final SourcePosition UNKNOWN = new SourcePosition(0, 0, 0, 0);

    public boolean isKnown() {
        return line > 0;
    }
}
