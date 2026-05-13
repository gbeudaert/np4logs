package io.np4logs.core.packet;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Métadonnées système d'un {@link LogPacket} : identifiants, trail INT-log,
 * référence au connecteur source et URI du schéma.
 */
public record LogMeta(
    UUID logId,
    UUID tenantId,
    UUID workspaceId,
    Instant ingestedAt,
    SourceRef source,
    List<TrailStep> trail,
    String schemaUri
) {

    public LogMeta {
        trail = List.copyOf(trail);
    }

    public static LogMeta create(UUID tenantId, UUID workspaceId, SourceRef source, String schemaUri) {
        return new LogMeta(
            UUID.randomUUID(),
            tenantId,
            workspaceId,
            Instant.now(),
            source,
            List.of(),
            schemaUri
        );
    }

    /** Retourne un nouveau {@code LogMeta} avec {@code step} ajouté au trail (copy-on-write). */
    public LogMeta withTrailStep(TrailStep step) {
        var newTrail = new ArrayList<>(trail);
        newTrail.add(step);
        return new LogMeta(logId, tenantId, workspaceId, ingestedAt, source, List.copyOf(newTrail), schemaUri);
    }
}
