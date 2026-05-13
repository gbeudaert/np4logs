package io.np4logs.dsl.ast.sink;

import io.np4logs.core.enums.SinkType;

import java.util.Optional;

/** Référence à un sink dans le DSL, utilisée dans les actions {@code mirror} et {@code table-miss: forward}. */
public record SinkRef(
    String name,
    SinkType type,
    Optional<String> topicOrPath
) {}
