package io.np4logs.dsl.ast;

import io.np4logs.dsl.ast.common.SourcePosition;
import io.np4logs.dsl.ast.pipeline.SequencePattern;
import net.jqwik.api.*;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.NotEmpty;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class DslAstPropertyTest {

    // --- SourcePosition ---

    @Property
    void isKnownWhenLinePositive(
            @ForAll @IntRange(min = 1) int line,
            @ForAll int col, @ForAll int endLine, @ForAll int endCol) {
        assertTrue(new SourcePosition(line, col, endLine, endCol).isKnown());
    }

    @Property
    void isUnknownWhenLineZero(@ForAll int col, @ForAll int endLine, @ForAll int endCol) {
        assertFalse(new SourcePosition(0, col, endLine, endCol).isKnown());
    }

    // --- ProgramMeta.idSafe() ---

    @Property
    void idSafeContainsOnlySafeChars(@ForAll String id) {
        String safe = new ProgramMeta(
            id, "1.0.0", Optional.empty(), Optional.empty(),
            Optional.empty(), Optional.empty(), List.of()
        ).idSafe();
        assertTrue(safe.matches("[a-zA-Z0-9_]*"),
            "idSafe() must only contain [a-zA-Z0-9_], got: \"" + safe + "\"");
    }

    @Property
    void idSafeIsDeterministic(@ForAll String id) {
        ProgramMeta meta = new ProgramMeta(
            id, "1.0.0", Optional.empty(), Optional.empty(),
            Optional.empty(), Optional.empty(), List.of()
        );
        assertEquals(meta.idSafe(), meta.idSafe());
    }

    // --- SequencePattern ---

    @Property
    void nonEmptyConditionsAlwaysProduceValidPattern(@ForAll @NotEmpty List<String> conditions) {
        assertDoesNotThrow(() -> new SequencePattern(conditions));
    }

    @Property
    void sequencePatternIsImmutableToExternalMutation(@ForAll @NotEmpty List<String> conditions) {
        ArrayList<String> mutable = new ArrayList<>(conditions);
        SequencePattern pattern = new SequencePattern(mutable);
        int originalSize = pattern.conditions().size();
        mutable.add("injected_after_construction");
        assertEquals(originalSize, pattern.conditions().size(),
            "SequencePattern must be immune to external list mutation");
    }

    @Property
    void sequencePatternConditionsAreUnmodifiable(@ForAll @NotEmpty List<String> conditions) {
        SequencePattern pattern = new SequencePattern(conditions);
        assertThrows(UnsupportedOperationException.class,
            () -> pattern.conditions().add("should_fail"));
    }
}
