package io.np4logs.core.enums;

/** Type de destination (sink) vers laquelle un log ou une alerte peut être routé. */
public enum SinkType {
    SENTINEL, SECOPS, KAFKA, FILE, WEBHOOK, OTLP
}
