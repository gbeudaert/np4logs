package io.np4logs.importer.sigma.translator;

import io.np4logs.core.field.FieldPath;
import io.np4logs.dsl.ast.action.ActionDecl;
import io.np4logs.dsl.ast.action.stmt.Stmt;
import io.np4logs.dsl.ast.common.DslDuration;
import io.np4logs.dsl.ast.common.SourcePosition;
import io.np4logs.dsl.ast.pipeline.PipelineDecl;
import io.np4logs.dsl.ast.pipeline.PipelineStmt;
import io.np4logs.dsl.ast.register.EvictionPolicy;
import io.np4logs.dsl.ast.register.RegisterDecl;
import io.np4logs.dsl.ast.table.ActionRef;
import io.np4logs.dsl.ast.table.MatchKind;
import io.np4logs.dsl.ast.table.MatchSpec;
import io.np4logs.dsl.ast.table.TableDecl;
import io.np4logs.dsl.ast.table.TableMissAction;
import io.np4logs.dsl.diagnostic.Diagnostic;
import io.np4logs.dsl.diagnostic.DiagnosticCode;
import io.np4logs.importer.sigma.model.*;

import java.util.*;

/**
 * Traduit le bloc {@code detection} Sigma en tables, actions et pipeline NP4Logs.
 */
final class DetectionTranslator {

    record DetectionResult(
        List<TableDecl> tables,
        List<ActionDecl> actions,
        List<RegisterDecl> registers,
        PipelineDecl pipeline
    ) {}

    DetectionResult translate(
        SigmaRule rule,
        String headerName,
        List<Diagnostic> diagnostics
    ) {
        SigmaDetection detection = rule.detection();
        String programId = slugify(rule.title());

        List<TableDecl> tables  = new ArrayList<>();
        List<ActionDecl> actions = new ArrayList<>();
        List<RegisterDecl> registers = new ArrayList<>();
        List<PipelineStmt> pipelineBody = new ArrayList<>();

        // One table per named selection
        for (Map.Entry<String, List<SigmaFieldMatch>> entry : detection.selections().entrySet()) {
            String selName = entry.getKey();
            List<SigmaFieldMatch> fieldMatches = entry.getValue();

            List<MatchSpec> keys = fieldMatches.stream()
                .map(fm -> new MatchSpec(FieldPath.of(sanitizeFieldName(fm.fieldName())),
                    modifierToMatchKind(fm.modifier()), SourcePosition.UNKNOWN))
                .toList();

            String actionName = "match_" + selName;
            ActionDecl action = new ActionDecl(
                actionName,
                List.of(),
                List.of(new Stmt.EmitAlert(buildAlertFields(rule), SourcePosition.UNKNOWN)),
                SourcePosition.UNKNOWN
            );
            actions.add(action);

            TableDecl table = new TableDecl(
                selName,
                OptionalInt.empty(),
                Optional.empty(),
                Optional.empty(),
                keys,
                List.of(new ActionRef(actionName, List.of(), SourcePosition.UNKNOWN)),
                new TableMissAction.Drop(),
                SourcePosition.UNKNOWN
            );
            tables.add(table);
        }

        // Build pipeline body from conditions
        for (SigmaCondition condition : detection.conditions()) {
            translateCondition(condition, pipelineBody, tables, actions, registers, rule, diagnostics);
        }

        // If no conditions were produced, apply all tables in order
        if (pipelineBody.isEmpty()) {
            tables.forEach(t -> pipelineBody.add(new PipelineStmt.Apply(t.name(), SourcePosition.UNKNOWN)));
        }

        PipelineDecl pipeline = new PipelineDecl(
            programId + "_pipeline",
            headerName,
            "log",
            List.copyOf(pipelineBody),
            SourcePosition.UNKNOWN
        );

        return new DetectionResult(
            List.copyOf(tables),
            List.copyOf(actions),
            List.copyOf(registers),
            pipeline
        );
    }

    private void translateCondition(
        SigmaCondition condition,
        List<PipelineStmt> pipelineBody,
        List<TableDecl> tables,
        List<ActionDecl> actions,
        List<RegisterDecl> registers,
        SigmaRule rule,
        List<Diagnostic> diagnostics
    ) {
        switch (condition) {
            case SigmaCondition.SelectionRef ref -> {
                pipelineBody.add(new PipelineStmt.Apply(ref.name(), SourcePosition.UNKNOWN));
            }
            case SigmaCondition.And and -> {
                // Apply each operand in series
                for (SigmaCondition op : and.operands()) {
                    translateCondition(op, pipelineBody, tables, actions, registers, rule, diagnostics);
                }
            }
            case SigmaCondition.Or or -> {
                // Simplified: apply all OR branches; full semantics require runtime logic
                for (SigmaCondition op : or.operands()) {
                    translateCondition(op, pipelineBody, tables, actions, registers, rule, diagnostics);
                }
            }
            case SigmaCondition.Not not -> {
                diagnostics.add(Diagnostic.warning(
                    DiagnosticCode.W_SIGMA_UNSUPPORTED_NOT,
                    "Sigma 'not' condition is not natively supported — rule may produce false positives",
                    SourcePosition.UNKNOWN
                ));
                translateCondition(not.operand(), pipelineBody, tables, actions, registers, rule, diagnostics);
            }
            case SigmaCondition.Count count -> {
                // count() by field > N → register + threshold action
                RegisterDecl register = new RegisterDecl(
                    "reg_" + count.selectionName(),
                    new io.np4logs.dsl.ast.header.FieldType.Str(256),
                    new io.np4logs.dsl.ast.header.FieldType.Counter(),
                    DslDuration.seconds(300),
                    OptionalLong.empty(),
                    EvictionPolicy.LRU,
                    SourcePosition.UNKNOWN
                );
                registers.add(register);

                String actionName = "count_threshold_" + count.selectionName();
                ActionDecl thresholdAction = new ActionDecl(
                    actionName,
                    List.of(),
                    List.of(
                        new Stmt.RegisterUpdate("reg_" + count.selectionName(), "counter + 1", SourcePosition.UNKNOWN),
                        new Stmt.EmitAlert(buildAlertFields(rule), SourcePosition.UNKNOWN)
                    ),
                    SourcePosition.UNKNOWN
                );
                actions.add(thresholdAction);

                pipelineBody.add(new PipelineStmt.Apply(count.selectionName(), SourcePosition.UNKNOWN));
            }
            case SigmaCondition.AllOf allOf -> {
                pipelineBody.add(new PipelineStmt.Apply(allOf.selectionPattern(), SourcePosition.UNKNOWN));
            }
            case SigmaCondition.OneOf oneOf -> {
                pipelineBody.add(new PipelineStmt.Apply(oneOf.selectionPattern(), SourcePosition.UNKNOWN));
            }
        }
    }

    private MatchKind modifierToMatchKind(Optional<String> modifier) {
        if (modifier.isEmpty()) return MatchKind.EXACT;
        return switch (modifier.get().toLowerCase()) {
            case "startswith", "endswith", "contains" -> MatchKind.REGEX;
            case "re"                                 -> MatchKind.REGEX;
            case "cidr"                               -> MatchKind.LPM;
            default                                   -> MatchKind.EXACT;
        };
    }

    private Map<String, String> buildAlertFields(SigmaRule rule) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("title",    rule.title());
        fields.put("severity", rule.level().toAlertSeverity().name());
        rule.description().ifPresent(d -> fields.put("description", d));
        return Map.copyOf(fields);
    }

    private String slugify(String title) {
        return title.toLowerCase().replaceAll("[^a-z0-9]+", "_").replaceAll("^_|_$", "");
    }

    private String sanitizeFieldName(String name) {
        return name.replaceAll("[^a-zA-Z0-9_]", "_");
    }
}
