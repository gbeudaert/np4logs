package io.np4logs.importer.sigma.translator;

import io.np4logs.dsl.ast.*;
import io.np4logs.dsl.ast.header.HeaderDecl;
import io.np4logs.dsl.diagnostic.Diagnostic;
import io.np4logs.importer.sigma.model.SigmaRule;

import java.util.List;
import java.util.Optional;

/** Orchestre la traduction d'une {@link SigmaRule} en {@link NP4LogsProgram}. */
public final class SigmaTranslator {

    private final List<Diagnostic> diagnostics;
    private final LogsourceMapper logsourceMapper = new LogsourceMapper();
    private final DetectionTranslator detectionTranslator = new DetectionTranslator();

    public SigmaTranslator(List<Diagnostic> diagnostics) {
        this.diagnostics = diagnostics;
    }

    public NP4LogsProgram translate(SigmaRule rule) {
        ProgramMeta meta = buildMeta(rule);
        HeaderDecl header = logsourceMapper.map(rule.logsource(), diagnostics);

        DetectionTranslator.DetectionResult detection =
            detectionTranslator.translate(rule, header.name(), diagnostics);

        List<HeaderDecl> headers = List.of(header);

        return new NP4LogsProgram(
            meta,
            List.of(),
            List.copyOf(headers),
            List.copyOf(detection.registers()),
            List.of(),
            List.copyOf(detection.tables()),
            List.copyOf(detection.actions()),
            List.of(detection.pipeline()),
            List.of()
        );
    }

    private ProgramMeta buildMeta(SigmaRule rule) {
        String id = rule.title().toLowerCase().replaceAll("[^a-z0-9]+", "_").replaceAll("^_|_$", "");

        Optional<MitreMeta> mitre = buildMitreMeta(rule.tags());

        return new ProgramMeta(
            id,
            "1.0.0",
            rule.author(),
            rule.description(),
            Optional.of(rule.level().toAlertSeverity()),
            mitre,
            List.of()
        );
    }

    private Optional<MitreMeta> buildMitreMeta(List<String> tags) {
        Optional<String> tactic    = Optional.empty();
        Optional<String> technique = Optional.empty();

        for (String tag : tags) {
            if (tag.startsWith("attack.t") && tag.length() > 8) {
                technique = Optional.of(tag.substring(7).toUpperCase());
            } else if (tag.startsWith("attack.") && !tag.startsWith("attack.t")) {
                tactic = Optional.of(tag.substring(7));
            }
        }

        if (tactic.isPresent() || technique.isPresent()) {
            return Optional.of(new MitreMeta(tactic, technique));
        }
        return Optional.empty();
    }
}
