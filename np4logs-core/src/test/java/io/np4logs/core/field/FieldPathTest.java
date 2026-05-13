package io.np4logs.core.field;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FieldPathTest {

    @Test
    void simplePathIsValid() {
        FieldPath p = FieldPath.of("src_ip");
        assertEquals("src_ip", p.value());
        assertFalse(p.isNested());
        assertEquals("src_ip", p.head());
        assertTrue(p.tail().isEmpty());
    }

    @Test
    void nestedPathSegments() {
        FieldPath p = FieldPath.of("user.name");
        assertTrue(p.isNested());
        assertEquals("user", p.head());
        assertTrue(p.tail().isPresent());
        assertEquals("name", p.tail().get().value());
        assertEquals(java.util.List.of("user", "name"), p.segments());
    }

    @Test
    void deeplyNestedPath() {
        FieldPath p = FieldPath.of("a.b.c");
        assertEquals("a", p.head());
        assertEquals("b.c", p.tail().get().value());
    }

    @Test
    void blankPathThrows() {
        assertThrows(IllegalArgumentException.class, () -> FieldPath.of(""));
        assertThrows(IllegalArgumentException.class, () -> FieldPath.of("   "));
    }

    @Test
    void nullPathThrows() {
        assertThrows(NullPointerException.class, () -> FieldPath.of(null));
    }

    @Test
    void invalidCharacterThrows() {
        assertThrows(IllegalArgumentException.class, () -> FieldPath.of("user-name"));
        assertThrows(IllegalArgumentException.class, () -> FieldPath.of("user name"));
        assertThrows(IllegalArgumentException.class, () -> FieldPath.of("user..name"));
    }
}
