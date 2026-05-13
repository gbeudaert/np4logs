package io.np4logs.importer.sigma;

import io.np4logs.dsl.ast.NP4LogsProgram;
import io.np4logs.dsl.ast.common.SourcePosition;
import io.np4logs.dsl.diagnostic.Diagnostic;
import io.np4logs.dsl.diagnostic.DiagnosticCode;
import io.np4logs.importer.sigma.model.SigmaRule;
import io.np4logs.importer.sigma.parser.SigmaParseException;
import io.np4logs.importer.sigma.parser.SigmaParser;
import io.np4logs.importer.sigma.translator.SigmaTranslator;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Point d'entrée public du module {@code np4logs-importer-sigma}.
 * Convertit des règles Sigma YAML en {@link NP4LogsProgram} (AST NP4Logs).
 *
 * <p><b>Constructions Sigma hors périmètre Phase 1 :</b>
 * <ul>
 *   <li>Corrélations Sigma v2 (support partiel — warning émis)</li>
 *   <li>Agrégations complexes : {@code min}, {@code max}, {@code avg}, {@code sum}</li>
 *   <li>Modificateur {@code |fieldref} (référence à un autre champ)</li>
 *   <li>Sigma multi-documents dans un seul fichier YAML</li>
 *   <li>Sigma {@code related:} (liens entre règles)</li>
 * </ul>
 */
public final class SigmaImporter {

    /** Importe une règle Sigma depuis un fichier. */
    public SigmaImportResult importFile(Path sigmaFile) {
        String yaml;
        try {
            yaml = Files.readString(sigmaFile, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read Sigma file: " + sigmaFile, e);
        }
        return importYaml(yaml, sigmaFile.toString());
    }

    /** Importe une règle Sigma depuis une chaîne YAML. */
    public SigmaImportResult importYaml(String yaml, String sourceName) {
        List<Diagnostic> diagnostics = new ArrayList<>();
        try {
            SigmaRule rule = new SigmaParser().parse(yaml, sourceName);
            NP4LogsProgram program = new SigmaTranslator(diagnostics).translate(rule);
            return new SigmaImportResult(Optional.of(program), List.copyOf(diagnostics));
        } catch (SigmaParseException e) {
            diagnostics.add(Diagnostic.error(
                DiagnosticCode.E_SIGMA_PARSE_ERROR, e.getMessage(), SourcePosition.UNKNOWN));
            return new SigmaImportResult(Optional.empty(), List.copyOf(diagnostics));
        }
    }
}
