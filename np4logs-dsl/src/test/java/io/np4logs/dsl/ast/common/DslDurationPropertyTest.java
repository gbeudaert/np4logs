package io.np4logs.dsl.ast.common;

import net.jqwik.api.*;
import net.jqwik.api.constraints.LongRange;

import static org.junit.jupiter.api.Assertions.*;

class DslDurationPropertyTest {

    @Property
    void roundTripMillis(@ForAll @LongRange(min = 1, max = 1_000_000_000L) long v) {
        assertEquals(v, DslDuration.millis(v).toJavaDuration().toMillis());
    }

    @Property
    void roundTripSeconds(@ForAll @LongRange(min = 1, max = 1_000_000_000L) long v) {
        assertEquals(v, DslDuration.seconds(v).toJavaDuration().toSeconds());
    }

    @Property
    void roundTripMinutes(@ForAll @LongRange(min = 1, max = 1_000_000_000L) long v) {
        assertEquals(v, DslDuration.minutes(v).toJavaDuration().toMinutes());
    }

    @Property
    void roundTripHours(@ForAll @LongRange(min = 1, max = 1_000_000_000L) long v) {
        assertEquals(v, DslDuration.hours(v).toJavaDuration().toHours());
    }

    @Property
    void roundTripDays(@ForAll @LongRange(min = 1, max = 1_000_000_000L) long v) {
        assertEquals(v, DslDuration.days(v).toJavaDuration().toDays());
    }

    @Property
    void unitOrderingIsStrictlyIncreasing(@ForAll @LongRange(min = 1, max = 100) long v) {
        long ms = DslDuration.millis(v).toJavaDuration().toMillis();
        long s  = DslDuration.seconds(v).toJavaDuration().toMillis();
        long m  = DslDuration.minutes(v).toJavaDuration().toMillis();
        long h  = DslDuration.hours(v).toJavaDuration().toMillis();
        long d  = DslDuration.days(v).toJavaDuration().toMillis();
        assertTrue(ms < s && s < m && m < h && h < d,
            "Unit ordering must be MS < S < M < H < D for v=" + v);
    }
}
