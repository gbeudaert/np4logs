package io.np4logs.importer.sigma.model;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Règle Sigma parsée depuis un document YAML. */
public record SigmaRule(
    String title,
    Optional<UUID> id,
    String status,
    Optional<String> description,
    SigmaLogsource logsource,
    SigmaDetection detection,
    List<String> falsepositives,
    SigmaLevel level,
    List<String> tags,
    Optional<String> author
) {

    public SigmaRule {
        falsepositives = List.copyOf(falsepositives);
        tags           = List.copyOf(tags);
    }
}
