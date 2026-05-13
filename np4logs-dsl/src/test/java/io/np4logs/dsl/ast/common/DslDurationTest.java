package io.np4logs.dsl.ast.common;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

class DslDurationTest {

    @Test
    void conversionMillis() {
        assertEquals(Duration.ofMillis(500), DslDuration.millis(500).toJavaDuration());
    }

    @Test
    void conversionSeconds() {
        assertEquals(Duration.ofSeconds(60), DslDuration.seconds(60).toJavaDuration());
    }

    @Test
    void conversionMinutes() {
        assertEquals(Duration.ofMinutes(5), DslDuration.minutes(5).toJavaDuration());
    }

    @Test
    void conversionHours() {
        assertEquals(Duration.ofHours(2), DslDuration.hours(2).toJavaDuration());
    }

    @Test
    void conversionDays() {
        assertEquals(Duration.ofDays(1), DslDuration.days(1).toJavaDuration());
    }
}
