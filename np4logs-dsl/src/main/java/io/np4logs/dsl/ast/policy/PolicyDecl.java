package io.np4logs.dsl.ast.policy;

import io.np4logs.dsl.ast.common.SourcePosition;

import java.util.List;

/** Politique DSL (RGPD, quotas…). Les règles sont opaques en Phase 1. */
public record PolicyDecl(
    String name,
    List<String> rules,
    SourcePosition position
) {

    public PolicyDecl {
        rules = List.copyOf(rules);
    }}
