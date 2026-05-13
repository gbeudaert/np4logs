---
layout: default
title: Sigma Import
nav_order: 5
---

# Sigma Import

NP4Logs includes a built-in Sigma importer (`np4logs-importer-sigma`) that converts [Sigma](https://sigmahq.io/) detection rules (YAML) into `NP4LogsProgram` AST. This is the first available way to produce NP4Logs rules today.

{: .note }
**Sigma and NP4Logs are complementary, not competitive.** Sigma is excellent for simple atomic detections. NP4Logs adds what Sigma cannot express: stateful registers, temporal sequences, GDPR enforcement, and sub-second detection.

---

## Java API

```java
SigmaImporter importer = new SigmaImporter();

// From a file
SigmaImportResult result = importer.importFile(Path.of("rule.yml"));

// From a YAML string
SigmaImportResult result = importer.importYaml(yamlContent);

// Inspect the result
NP4LogsProgram program = result.program();  // the AST
List<Diagnostic>   warnings = result.warnings(); // conversion warnings
List<String>       skipped  = result.skippedConstructs(); // unsupported features
```

`SigmaImportResult` always returns a program (possibly partial) and a list of diagnostics — it never throws on unsupported constructs.

---

## Supported Sigma features

| Sigma feature | NP4Logs mapping |
|---|---|
| `detection.selection.*` (field matches) | → `TableDecl` with `exact` / `regex` match |
| `condition: selection_A and selection_B` | → multi-key `TableDecl` |
| `condition: selection_A or selection_B` | → two `TableDecl` entries |
| `condition: not selection_A` | → negated condition in table |
| `condition: count(...) by ... > N` | → `RegisterDecl` + threshold action |
| Modifiers: `\|contains`, `\|startswith`, `\|endswith` | → `REGEX` match kind |
| Modifiers: `\|cidr` | → `LPM` match kind |
| Modifiers: `\|re` | → `REGEX` match kind |
| Logsource: `windows`, `linux`, `webserver` | → mapped to OCSF headers |
| Severity / level | → `meta.severity` |
| MITRE tags | → `meta.mitre` |
| Sigma v2 `type: event_count` correlation | → `RegisterDecl` |
| Sigma v2 `type: temporal` correlation | → `SequenceDecl` |
| `all-of` / `1-of-them` conditions | → composite table conditions |

Coverage target: **≥ 90% of SigmaHQ "stable" rules** with full semantic equivalence.

---

## Example conversion

### Input — Sigma rule (YAML)

```yaml
title: Failed Login Attempts
id: d7f0b8a1-4e2c-4b7f-9a5e-1c3d2f6e8b9a
status: stable
description: Detects multiple failed login attempts
logsource:
  category: authentication
  product: windows
detection:
  selection:
    EventID: 4625
  condition: selection | count() by SubjectUserName > 5
level: medium
tags:
  - attack.credential_access
  - attack.t1110
```

### Output — NP4Logs DSL (AST produced by `SigmaImporter`)

```text
meta {
  id:          "d7f0b8a1-4e2c-4b7f-9a5e-1c3d2f6e8b9a";
  version:     "1.0.0";
  severity:    medium;
  description: "Detects multiple failed login attempts";
  mitre: { tactic: "TA0006"; technique: "T1110"; };
  sigma-source: "d7f0b8a1-4e2c-4b7f-9a5e-1c3d2f6e8b9a";
}

header WinAuthLog : ocsf.authentication {
  use: { time, activity_id, user.name, status_code };
}

register failure_count {
  key:    WinAuthLog.user.name;
  value:  counter;
  window: 60s;
}

table detect_failures {
  key      = { WinAuthLog.activity_id: exact };
  actions  = { count_and_check };
  priority = 100;
  table_miss = forward;
}

pipeline win_auth_pipeline(input WinAuthLog as log) {
  apply(detect_failures);
}

action count_and_check(log: WinAuthLog) {
  failure_count.update(log.user.name, fn(c) => { c = c + 1; });
  if (failure_count.get(log.user.name) > 5) {
    emit alert {
      severity: medium;
      title:    "Failed Login Attempts";
      entities: { user: log.user.name; };
    };
    failure_count.reset(log.user.name);
  }
}
```

---

## Logsource mapping

The importer maps Sigma `logsource` to NP4Logs headers:

| Sigma logsource | NP4Logs header |
|---|---|
| `category: authentication` | `ocsf.authentication` |
| `category: network_connection` | `ocsf.network_activity` |
| `category: file_event` | `ocsf.file_activity` |
| `category: process_creation` | `ocsf.process_activity` |
| `product: windows, category: security` | `ocsf.authentication` + Windows event ID mapping |
| `product: linux, service: sshd` | `ocsf.authentication` + Syslog SSH fields |
| `product: webserver` | `ocsf.http_activity` |
| Unknown logsource | Custom header with raw field mapping + `W-LOGSOURCE-001` warning |

---

## Graceful degradation

Unsupported Sigma constructs produce **warnings, not errors**. The importer always returns a usable AST:

- Unsupported construct → warning in `result.warnings()`, construct skipped.
- Unknown logsource → generic header + `W-LOGSOURCE-001`.
- Roota extensions / proprietary backends → warning, best-effort mapping.

---

## Post-import refinements (planned)

After the compiler (Phase 2) is available, the workflow will be:

1. **Add `@pii` annotations** to fields containing user identifiers.
2. **Add GDPR actions** (`hash`, `redact`) if your policies require them.
3. **Add `targets: [sentinel, secops]`** to compile to both SIEMs.
4. **Run the parity check** to verify both outputs are equivalent.
