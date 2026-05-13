package io.np4logs.core.packet;

import io.np4logs.core.enums.ConnectorType;

import java.util.UUID;

/**
 * Référence au connecteur d'origine d'un log.
 * {@code address} est une chaîne libre, ex. {@code "kafka:my-topic"} ou
 * {@code "rest:/api/v1/logs/in"}.
 */
public record SourceRef(
    UUID connectorId,
    ConnectorType type,
    String address
) {}
