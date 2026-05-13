package io.np4logs.dsl.ast.common;

import java.time.Duration;

/**
 * Durée exprimée dans le DSL NP4Logs (valeur entière + unité).
 * Convertible en {@link Duration} Java.
 */
public record DslDuration(long value, DslDuration.Unit unit) {

    public enum Unit { MS, S, M, H, D }

    public Duration toJavaDuration() {
        return switch (unit) {
            case MS -> Duration.ofMillis(value);
            case S  -> Duration.ofSeconds(value);
            case M  -> Duration.ofMinutes(value);
            case H  -> Duration.ofHours(value);
            case D  -> Duration.ofDays(value);
        };
    }

    public static DslDuration millis(long v)  { return new DslDuration(v, Unit.MS); }
    public static DslDuration seconds(long v) { return new DslDuration(v, Unit.S); }
    public static DslDuration minutes(long v) { return new DslDuration(v, Unit.M); }
    public static DslDuration hours(long v)   { return new DslDuration(v, Unit.H); }
    public static DslDuration days(long v)    { return new DslDuration(v, Unit.D); }
}
