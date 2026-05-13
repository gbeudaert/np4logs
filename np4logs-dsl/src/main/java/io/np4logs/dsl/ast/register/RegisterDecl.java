package io.np4logs.dsl.ast.register;

import io.np4logs.dsl.ast.common.DslDuration;
import io.np4logs.dsl.ast.common.SourcePosition;
import io.np4logs.dsl.ast.header.FieldType;

import java.util.OptionalLong;

/**
 * Déclaration d'un register stateful DSL, équivalent des registers P4.
 * Les registers partagent un état entre plusieurs logs qui ont la même clé,
 * dans une fenêtre temporelle {@code window}.
 */
public record RegisterDecl(
    String name,
    FieldType keyType,
    FieldType valueType,
    DslDuration window,
    OptionalLong maxEntries,
    EvictionPolicy eviction,
    SourcePosition position
) {}
