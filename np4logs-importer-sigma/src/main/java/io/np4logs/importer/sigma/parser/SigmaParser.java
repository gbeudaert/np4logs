package io.np4logs.importer.sigma.parser;

import io.np4logs.importer.sigma.model.*;
import org.snakeyaml.engine.v2.api.Load;
import org.snakeyaml.engine.v2.api.LoadSettings;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Parse un document YAML Sigma en un {@link SigmaRule} Java. */
public final class SigmaParser {

    private static final LoadSettings SETTINGS = LoadSettings.builder()
        .setLabel("SigmaRule")
        .build();

    private static final Pattern COUNT_PATTERN =
        Pattern.compile("(\\w+)\\s*\\|\\s*count\\(\\)\\s+by\\s+(\\w+)\\s*>\\s*(\\d+)");

    @SuppressWarnings("unchecked")
    public SigmaRule parse(String yaml, String sourceName) {
        Load loader = new Load(SETTINGS);
        Object raw;
        try {
            raw = loader.loadFromString(yaml);
        } catch (Exception e) {
            throw new SigmaParseException("YAML parse error in " + sourceName + ": " + e.getMessage(), e);
        }
        if (!(raw instanceof Map)) {
            throw new SigmaParseException("Root element must be a mapping in " + sourceName);
        }
        Map<String, Object> map = (Map<String, Object>) raw;
        return parseRule(map, sourceName);
    }

    @SuppressWarnings("unchecked")
    private SigmaRule parseRule(Map<String, Object> map, String sourceName) {
        String title = requireString(map, "title", sourceName);
        Optional<UUID> id = Optional.ofNullable((String) map.get("id"))
            .map(s -> { try { return UUID.fromString(s); } catch (IllegalArgumentException e) { return null; } });
        String status  = optionalString(map, "status", "experimental");
        Optional<String> description = Optional.ofNullable(optionalString(map, "description", null));
        Optional<String> author      = Optional.ofNullable(optionalString(map, "author", null));
        SigmaLevel level = SigmaLevel.fromString(optionalString(map, "level", "medium"));

        List<String> tags = toStringList(map.get("tags"));
        List<String> fp   = toStringList(map.get("falsepositives"));

        SigmaLogsource logsource = parseLogsource(
            (Map<String, Object>) map.getOrDefault("logsource", Map.of()), sourceName);
        SigmaDetection detection = parseDetection(
            (Map<String, Object>) map.getOrDefault("detection", Map.of()), sourceName);

        return new SigmaRule(title, id, status, description, logsource, detection, fp, level, tags, author);
    }

    private SigmaLogsource parseLogsource(Map<String, Object> map, String sourceName) {
        return SigmaLogsource.of(
            Optional.ofNullable(optionalString(map, "product", null)),
            Optional.ofNullable(optionalString(map, "service", null)),
            Optional.ofNullable(optionalString(map, "category", null))
        );
    }

    @SuppressWarnings("unchecked")
    private SigmaDetection parseDetection(Map<String, Object> map, String sourceName) {
        Map<String, List<SigmaFieldMatch>> selections = new LinkedHashMap<>();
        List<SigmaCondition> conditions = new ArrayList<>();

        for (Map.Entry<String, Object> entry : map.entrySet()) {
            String key = entry.getKey();
            if (key.equals("condition")) continue;
            if (entry.getValue() instanceof Map<?, ?> selMap) {
                List<SigmaFieldMatch> matches = parseSelection((Map<String, Object>) selMap);
                selections.put(key, matches);
            }
        }

        Object conditionRaw = map.get("condition");
        if (conditionRaw instanceof String condStr) {
            conditions.add(parseConditionString(condStr.trim()));
        } else if (conditionRaw instanceof List<?> condList) {
            for (Object c : condList) {
                if (c instanceof String s) conditions.add(parseConditionString(s.trim()));
            }
        }

        return new SigmaDetection(Map.copyOf(selections), List.copyOf(conditions));
    }

    private List<SigmaFieldMatch> parseSelection(Map<String, Object> selMap) {
        List<SigmaFieldMatch> matches = new ArrayList<>();
        for (Map.Entry<String, Object> entry : selMap.entrySet()) {
            String rawKey = entry.getKey();
            String fieldName;
            Optional<String> modifier;
            int pipeIdx = rawKey.indexOf('|');
            if (pipeIdx >= 0) {
                fieldName = rawKey.substring(0, pipeIdx).trim();
                modifier  = Optional.of(rawKey.substring(pipeIdx + 1).trim());
            } else {
                fieldName = rawKey.trim();
                modifier  = Optional.empty();
            }
            List<Object> values = toObjectList(entry.getValue());
            matches.add(new SigmaFieldMatch(fieldName, modifier, values));
        }
        return List.copyOf(matches);
    }

    private SigmaCondition parseConditionString(String cond) {
        // count() pattern: "selection | count() by field > N"
        Matcher countMatcher = COUNT_PATTERN.matcher(cond);
        if (countMatcher.find()) {
            return new SigmaCondition.Count(
                countMatcher.group(1),
                countMatcher.group(2),
                Integer.parseInt(countMatcher.group(3))
            );
        }
        // not <selection>
        if (cond.startsWith("not ")) {
            return new SigmaCondition.Not(parseConditionString(cond.substring(4).trim()));
        }
        // <A> and <B>
        if (cond.contains(" and ")) {
            String[] parts = cond.split(" and ", 2);
            List<SigmaCondition> operands = new ArrayList<>();
            operands.add(parseConditionString(parts[0].trim()));
            operands.add(parseConditionString(parts[1].trim()));
            return new SigmaCondition.And(List.copyOf(operands));
        }
        // <A> or <B>
        if (cond.contains(" or ")) {
            String[] parts = cond.split(" or ", 2);
            List<SigmaCondition> operands = new ArrayList<>();
            operands.add(parseConditionString(parts[0].trim()));
            operands.add(parseConditionString(parts[1].trim()));
            return new SigmaCondition.Or(List.copyOf(operands));
        }
        // 1 of selection*
        if (cond.startsWith("1 of ")) {
            return new SigmaCondition.OneOf(cond.substring(5).trim());
        }
        // all of selection*
        if (cond.startsWith("all of ")) {
            return new SigmaCondition.AllOf(cond.substring(7).trim());
        }
        // simple reference
        return new SigmaCondition.SelectionRef(cond);
    }

    private String requireString(Map<String, Object> map, String key, String sourceName) {
        Object val = map.get(key);
        if (val == null) throw new SigmaParseException("Missing required field '" + key + "' in " + sourceName);
        return val.toString();
    }

    private String optionalString(Map<String, Object> map, String key, String defaultVal) {
        Object val = map.get(key);
        return val == null ? defaultVal : val.toString();
    }

    private List<String> toStringList(Object raw) {
        if (raw == null) return List.of();
        if (raw instanceof List<?> list) return list.stream().map(Object::toString).toList();
        return List.of(raw.toString());
    }

    private List<Object> toObjectList(Object raw) {
        if (raw == null) return List.of();
        if (raw instanceof List<?> list) return List.copyOf(list);
        return List.of(raw);
    }
}
