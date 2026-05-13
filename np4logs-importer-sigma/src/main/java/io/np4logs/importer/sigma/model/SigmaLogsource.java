package io.np4logs.importer.sigma.model;

import java.util.Optional;

/** Source de log Sigma : triplet {product, service, category}. */
public record SigmaLogsource(
    Optional<String> product,
    Optional<String> service,
    Optional<String> category
) {

    public static SigmaLogsource of(Optional<String> product, Optional<String> service, Optional<String> category) {
        return new SigmaLogsource(product, service, category);
    }
}
