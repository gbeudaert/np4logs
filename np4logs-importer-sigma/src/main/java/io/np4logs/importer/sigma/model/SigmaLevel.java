package io.np4logs.importer.sigma.model;

import io.np4logs.core.enums.AlertSeverity;

/** Niveau de sévérité d'une règle Sigma, mappé vers {@link AlertSeverity}. */
public enum SigmaLevel {
    INFORMATIONAL, LOW, MEDIUM, HIGH, CRITICAL;

    public AlertSeverity toAlertSeverity() {
        return switch (this) {
            case INFORMATIONAL -> AlertSeverity.INFORMATIONAL;
            case LOW           -> AlertSeverity.LOW;
            case MEDIUM        -> AlertSeverity.MEDIUM;
            case HIGH          -> AlertSeverity.HIGH;
            case CRITICAL      -> AlertSeverity.CRITICAL;
        };
    }

    public static SigmaLevel fromString(String s) {
        if (s == null) return MEDIUM;
        return switch (s.toLowerCase()) {
            case "informational" -> INFORMATIONAL;
            case "low"           -> LOW;
            case "medium"        -> MEDIUM;
            case "high"          -> HIGH;
            case "critical"      -> CRITICAL;
            default              -> MEDIUM;
        };
    }
}
