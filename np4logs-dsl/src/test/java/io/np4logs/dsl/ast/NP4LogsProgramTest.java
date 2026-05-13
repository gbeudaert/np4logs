package io.np4logs.dsl.ast;

import io.np4logs.core.enums.AlertSeverity;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class NP4LogsProgramTest {

    private static ProgramMeta meta() {
        return new ProgramMeta(
            "brute_force_detect", "1.0.0",
            Optional.of("test"), Optional.of("test program"),
            Optional.of(AlertSeverity.HIGH),
            Optional.empty(), List.of("sentinel", "secops")
        );
    }

    @Test
    void emptyProgramHasEmptyLists() {
        NP4LogsProgram prog = NP4LogsProgram.empty(meta());
        assertTrue(prog.headers().isEmpty());
        assertTrue(prog.tables().isEmpty());
        assertTrue(prog.actions().isEmpty());
        assertTrue(prog.pipelines().isEmpty());
    }

    @Test
    void idSafeReplacesSpecialChars() {
        ProgramMeta m = new ProgramMeta(
            "brute-force detect", "1.0.0",
            Optional.empty(), Optional.empty(),
            Optional.empty(), Optional.empty(), List.of()
        );
        assertEquals("brute_force_detect", m.idSafe());
    }
}
