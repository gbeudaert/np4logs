package io.np4logs.core.field;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Chemin typé vers un champ de log, ex. {@code src_ip} ou {@code user.name}.
 * Les segments sont séparés par des points ; chaque segment ne contient que
 * des caractères {@code [a-zA-Z0-9_]}.
 * Immuable et validé à la construction (fail-fast).
 */
public record FieldPath(String value) {

    private static final java.util.regex.Pattern SEGMENT = java.util.regex.Pattern.compile("[a-zA-Z0-9_]+");

    public FieldPath {
        Objects.requireNonNull(value, "FieldPath must not be null");
        if (value.isBlank()) throw new IllegalArgumentException("FieldPath must not be blank");
        for (String seg : value.split("\\.", -1)) {
            if (!SEGMENT.matcher(seg).matches()) {
                throw new IllegalArgumentException(
                    "Invalid FieldPath segment '" + seg + "' in '" + value + "'");
            }
        }
    }

    public static FieldPath of(String value) {
        return new FieldPath(value);
    }

    public List<String> segments() {
        return List.of(value.split("\\."));
    }

    public boolean isNested() {
        return value.contains(".");
    }

    public String head() {
        return segments().getFirst();
    }

    public Optional<FieldPath> tail() {
        List<String> segs = segments();
        if (segs.size() <= 1) return Optional.empty();
        return Optional.of(new FieldPath(String.join(".", segs.subList(1, segs.size()))));
    }
}
