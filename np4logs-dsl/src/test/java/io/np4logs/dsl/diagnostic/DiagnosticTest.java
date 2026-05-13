package io.np4logs.dsl.diagnostic;

import io.np4logs.dsl.ast.common.SourcePosition;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DiagnosticTest {

    @Test
    void errorIsRecognized() {
        Diagnostic d = Diagnostic.error(DiagnosticCode.E001_UNKNOWN_HEADER, "Unknown header 'foo'", SourcePosition.UNKNOWN);
        assertTrue(d.isError());
        assertFalse(d.isWarning());
        assertEquals(DiagnosticSeverity.ERROR, d.severity());
        assertTrue(d.position().isPresent());
    }

    @Test
    void warningIsRecognized() {
        Diagnostic d = Diagnostic.warning(DiagnosticCode.W001_UNUSED_TABLE, "Table 't' is unused", SourcePosition.UNKNOWN);
        assertFalse(d.isError());
        assertTrue(d.isWarning());
    }

    @Test
    void infoHasNoPosition() {
        Diagnostic d = Diagnostic.info(DiagnosticCode.I001_IMPLICIT_PRIORITY, "Implicit priority assigned");
        assertTrue(d.position().isEmpty());
    }
}
