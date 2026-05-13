package io.np4logs.dsl.diagnostic;

import io.np4logs.dsl.ast.common.SourcePosition;

import java.util.Optional;

/**
 * Erreur, warning ou info émis par le compilateur ou un importer NP4Logs.
 * Les codes suivent la convention {@code NP4-E-xxx} / {@code NP4-W-xxx} / {@code NP4-I-xxx}.
 */
public record Diagnostic(
    DiagnosticSeverity severity,
    String code,
    String message,
    Optional<SourcePosition> position,
    Optional<String> hint
) {

    public static Diagnostic error(DiagnosticCode code, String message, SourcePosition pos) {
        return new Diagnostic(DiagnosticSeverity.ERROR, code.name(), message, Optional.of(pos), Optional.empty());
    }

    public static Diagnostic warning(DiagnosticCode code, String message, SourcePosition pos) {
        return new Diagnostic(DiagnosticSeverity.WARNING, code.name(), message, Optional.of(pos), Optional.empty());
    }

    public static Diagnostic info(DiagnosticCode code, String message) {
        return new Diagnostic(DiagnosticSeverity.INFO, code.name(), message, Optional.empty(), Optional.empty());
    }

    public boolean isError()   { return severity == DiagnosticSeverity.ERROR; }
    public boolean isWarning() { return severity == DiagnosticSeverity.WARNING; }
}
