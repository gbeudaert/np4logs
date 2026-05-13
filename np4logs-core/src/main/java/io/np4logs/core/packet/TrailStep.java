package io.np4logs.core.packet;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Une étape du trail INT-log : enregistrement d'une règle déclenchée
 * et des transformations appliquées au log à cette étape.
 */
public record TrailStep(
    Instant timestamp,
    String nodeId,
    UUID ruleId,
    String ruleVersion,
    String actionId,
    List<FieldOp> transformations,
    Optional<byte[]> registerStateHash,
    Optional<byte[]> signature
) {

    public TrailStep {
        transformations = List.copyOf(transformations);
    }
}
