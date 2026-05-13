package io.np4logs.core.packet;

import java.util.Map;
import java.util.Optional;

/**
 * Log en transit dans le pipeline match-action NP4Logs.
 * Immuable ; toute modification passe par les méthodes {@code with*}
 * qui retournent une nouvelle instance (copy-on-write).
 *
 * <p>En mode data plane haute performance (Phase 3), les instances seront
 * gérées par un object pool pour éviter les allocations GC dans le chemin chaud.
 */
public record LogPacket(
    LogMeta meta,
    Map<String, Object> headers,
    Map<String, Object> payload,
    byte[] rawBytes
) {

    public static LogPacket of(LogMeta meta, Map<String, Object> headers) {
        return new LogPacket(meta, Map.copyOf(headers), Map.of(), new byte[0]);
    }

    /** Retourne un nouveau {@code LogPacket} avec l'étape ajoutée au trail. */
    public LogPacket withTrailStep(TrailStep step) {
        return new LogPacket(meta.withTrailStep(step), headers, payload, rawBytes);
    }

    /** Retourne la valeur du champ structuré {@code fieldName}, ou vide s'il est absent. */
    public Optional<Object> header(String fieldName) {
        return Optional.ofNullable(headers.get(fieldName));
    }
}
