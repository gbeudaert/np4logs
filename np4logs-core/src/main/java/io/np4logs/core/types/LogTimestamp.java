package io.np4logs.core.types;

import java.time.Instant;
import java.util.Objects;

/** Wrapper sur {@link Instant} ancré en UTC, représentant l'horodatage d'un log. */
public record LogTimestamp(Instant value) {

    public LogTimestamp {
        Objects.requireNonNull(value, "LogTimestamp value must not be null");
    }

    public static LogTimestamp now() {
        return new LogTimestamp(Instant.now());
    }

    public static LogTimestamp of(Instant instant) {
        return new LogTimestamp(instant);
    }

    public static LogTimestamp parse(String iso8601) {
        return new LogTimestamp(Instant.parse(iso8601));
    }
}
