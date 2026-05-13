package io.np4logs.dsl.ast;

import io.np4logs.core.enums.AlertSeverity;

import java.util.List;
import java.util.Optional;

/** Métadonnées d'en-tête d'un programme DSL NP4Logs. */
public record ProgramMeta(
    String id,
    String version,
    Optional<String> author,
    Optional<String> description,
    Optional<AlertSeverity> severity,
    Optional<MitreMeta> mitre,
    List<String> targets
) {

    public ProgramMeta {
        targets = List.copyOf(targets);
    }

    /** Retourne l'identifiant dans un format sûr pour les identifiants générés (ex. noms de classe). */
    public String idSafe() {
        return id.replaceAll("[^a-zA-Z0-9_]", "_");
    }
}
