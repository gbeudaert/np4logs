package io.np4logs.core.enums;

/** Type de connecteur d'entrée par lequel un log est ingéré dans l'agent. */
public enum ConnectorType {
    REST, KAFKA, OTLP, SYSLOG
}
