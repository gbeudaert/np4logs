package io.np4logs.importer.sigma.translator;

import io.np4logs.dsl.ast.common.SourcePosition;
import io.np4logs.dsl.diagnostic.Diagnostic;
import io.np4logs.dsl.diagnostic.DiagnosticCode;
import io.np4logs.importer.sigma.model.SigmaCorrelation;

import java.util.List;

/**
 * Traducteur de corrélations Sigma v2 — support partiel en Phase 1.
 * Émet un warning et ne produit aucune construction DSL.
 */
final class CorrelationTranslator {

    void translate(SigmaCorrelation correlation, List<Diagnostic> diagnostics) {
        diagnostics.add(Diagnostic.warning(
            DiagnosticCode.W_SIGMA_CORRELATION_V2,
            "Sigma v2 correlation type '" + correlation.type() + "' is not fully supported in Phase 1 — skipped",
            SourcePosition.UNKNOWN
        ));
    }
}
