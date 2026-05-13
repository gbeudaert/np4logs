package io.np4logs.importer.sigma;

import io.np4logs.dsl.ast.NP4LogsProgram;
import io.np4logs.dsl.ast.table.MatchKind;
import io.np4logs.dsl.ast.table.TableDecl;
import io.np4logs.dsl.diagnostic.Diagnostic;
import io.np4logs.dsl.diagnostic.DiagnosticSeverity;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class SigmaImporterTest {

    private static final Path SIGMA_DIR = Path.of("src/test/resources/sigma");
    private final SigmaImporter importer = new SigmaImporter();

    @Test
    void importSimpleEventIdRule() {
        SigmaImportResult result = importer.importFile(SIGMA_DIR.resolve("simple-eventid.yml"));

        assertTrue(result.isSuccess(), "Expected success but got diagnostics: " + result.diagnostics());
        NP4LogsProgram program = result.program().get();

        assertEquals(1, program.headers().size());
        assertEquals(1, program.tables().size());

        TableDecl table = program.tables().getFirst();
        assertEquals(1, table.keys().size());
        assertEquals(MatchKind.EXACT, table.keys().getFirst().kind());

        assertTrue(result.diagnostics().stream().noneMatch(Diagnostic::isError));
    }

    @Test
    void importMultiFieldRule() {
        SigmaImportResult result = importer.importFile(SIGMA_DIR.resolve("multi-field.yml"));

        assertTrue(result.isSuccess());
        NP4LogsProgram program = result.program().get();

        TableDecl table = program.tables().getFirst();
        assertEquals(2, table.keys().size(), "Two fields in selection → two match specs");
    }

    @Test
    void importOrConditionRule() {
        SigmaImportResult result = importer.importFile(SIGMA_DIR.resolve("or-conditions.yml"));

        assertTrue(result.isSuccess());
        NP4LogsProgram program = result.program().get();
        assertEquals(2, program.tables().size(), "Two named selections → two tables");
    }

    @Test
    void importCountThresholdRule() {
        SigmaImportResult result = importer.importFile(SIGMA_DIR.resolve("count-threshold.yml"));

        assertTrue(result.isSuccess());
        NP4LogsProgram program = result.program().get();
        assertFalse(program.registers().isEmpty(), "count() condition should produce a register");
    }

    @Test
    void importUnknownLogsourceEmitsWarning() {
        SigmaImportResult result = importer.importFile(SIGMA_DIR.resolve("unknown-logsource.yml"));

        assertTrue(result.isSuccess());
        assertTrue(result.diagnostics().stream()
            .anyMatch(d -> d.severity() == DiagnosticSeverity.WARNING),
            "Unknown logsource should emit a warning");
    }

    @Test
    void importInvalidYamlReturnsError() {
        SigmaImportResult result = importer.importYaml("not: [valid: yaml: {", "inline-test");

        assertFalse(result.isSuccess());
        assertTrue(result.diagnostics().stream().anyMatch(Diagnostic::isError));
    }

    @Test
    void importMissingTitleReturnsError() {
        String yaml = """
            status: stable
            logsource:
                product: windows
                service: security
            detection:
                selection:
                    EventID: 4625
                condition: selection
            level: medium
            """;
        SigmaImportResult result = importer.importYaml(yaml, "missing-title-test");

        assertFalse(result.isSuccess());
        assertTrue(result.diagnostics().stream().anyMatch(Diagnostic::isError));
    }
}
