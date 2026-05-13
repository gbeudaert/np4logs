package io.np4logs.importer.sigma;

import io.np4logs.dsl.ast.NP4LogsProgram;
import io.np4logs.dsl.diagnostic.Diagnostic;

import java.util.List;
import java.util.Optional;

/** Résultat d'un import Sigma : programme AST NP4Logs + liste de diagnostics. */
public record SigmaImportResult(
    Optional<NP4LogsProgram> program,
    List<Diagnostic> diagnostics
) {

    public boolean isSuccess() {
        return program.isPresent() && diagnostics.stream().noneMatch(Diagnostic::isError);
    }
}
