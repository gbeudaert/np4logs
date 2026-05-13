---
layout: default
title: Core Concepts
parent: Getting Started
nav_order: 1
---

# Core Concepts

NP4Logs borrows its mental model from two well-studied fields: **P4** (programmable data planes) and **OpenFlow** (software-defined networking). You don't need to know either — this page explains what you need.

---

## The OpenFlow analogy

Think of NP4Logs as a **software network switch, but for log events** instead of network packets.

| Networking (OpenFlow) | NP4Logs |
|---|---|
| Physical port receiving packets | **Connector** (REST, Kafka, OTLP, Syslog) |
| Flow table with match-action rules | **Table** (DSL construct) |
| Actions: forward, drop, modify, mirror | Actions: `emit alert`, `drop`, `hash/redact`, `mirror` |
| Physical port sending packets | **Sink** (Sentinel, SecOps, Kafka, webhook…) |
| OpenFlow controller (remote rule push) | **Control plane** (V2, planned) |
| `idle_timeout` / `hard_timeout` | Same primitives, same semantics |
| Table-miss default action | **table_miss**: `forward` / `drop` / `escalate` |

This analogy is structural: the semantics of rule priority, table-miss, atomic rule updates, and graceful degradation are all inherited from OpenFlow 1.5.

---

## The DSL

The NP4Logs DSL is a declarative language with seven top-level constructs. Every rule file (`.lp` extension) is a composition of these constructs.

### `header` — log schema

Defines the typed schema of an incoming log. Think of it as a struct declaration.

```text
header AuthLog : ocsf.authentication {
  use: { time, activity_id, src_endpoint.ip, user.email, status };
}
```

Built-in schema libraries for **OCSF v1.3+**, **ECS**, and **OpenTelemetry Logs** are provided.

### `register` — stateful memory

Shared state between logs that share a key, with a time window. Enables counting failures, tracking sequences.

```text
register login_state {
  key:    AuthLog.src_endpoint.ip;
  value:  record { fail_count: counter; };
  window: 60s;
}
```

### `table` — match-action rule

A prioritized set of match conditions mapped to actions. Analogous to an OpenFlow flow table.

```text
table classify_auth {
  key      = { AuthLog.activity_id: exact };
  actions  = { track_failure; raise_alert; pass_through };
  priority = 100;
  table_miss = forward;
}
```

### `action` — effects

Named blocks of statements executed when a table entry matches.

```text
action raise_alert(log: AuthLog) {
  emit alert {
    severity: high;
    title:    "Brute-force detected";
    entities: { ip: log.src_endpoint.ip; };
  };
}
```

### `pipeline` — composition

Describes the order in which tables and sequences are applied.

```text
pipeline auth_detect(input AuthLog as log) {
  apply(classify_auth);
  sequence(
    [log.activity_id == AuthFailure] then
    [log.activity_id == AuthSuccess]
    within 60s by log.src_endpoint.ip
    => raise_alert(log)
  );
}
```

### `sequence` — temporal pattern detection

CEP (Complex Event Processing): detect ordered sequences of events within a time window.

### `policy` — transverse policies

Cross-cutting rules (GDPR, quotas) applied to all logs before any sink.

```text
policy gdpr_eu {
  apply_to: all;
  rules: { hash(AuthLog.user.email, algorithm: blake3); };
}
```

---

## AST and IR

Internally, NP4Logs distinguishes two representations of a rule, both of type `NP4LogsProgram`:

| Representation | Produced by | Contains |
|---|---|---|
| **AST** (Abstract Syntax Tree) | Parser / Sigma importer | Source positions, parse-time structure |
| **IR** (Intermediate Representation) | IR builder (Phase 2) | Flattened, validated, optimized; no source positions |

The AST is the **stable public contract** — all compiler backends (bytecode, KQL, YARA-L) consume IR built from the AST.

---

## Portability markers

Not all DSL constructs compile to all targets:

| Marker | Meaning |
|---|---|
| ✅ **portable** | Works on runtime, Sentinel, and SecOps |
| ⚠️ **partial** | Works, but with documented semantic differences between SIEM targets |
| 🔴 **runtime-only** | Cannot be expressed in any SIEM; requires the NP4Logs runtime |

Examples: sub-second sequences, `mirror`, `throttle`, high-frequency registers → **runtime-only**.
Drop, hash, truncate, simple field matches → **portable**.

---

## Sigma compatibility

NP4Logs is designed to **complement, not replace** Sigma. The `SigmaImporter` converts Sigma YAML rules to `NP4LogsProgram` AST — giving them stateful capabilities, GDPR actions, and multi-SIEM portability that Sigma alone cannot express.

See [Sigma Import](../sigma-import) for details.

---

## What's coming

The Phase 1 library (`np4logs-core`, `np4logs-dsl`, `np4logs-importer-sigma`) is the foundation. Subsequent phases add:

- **Phase 2** — Parser (ANTLR4 grammar), static analyzer, compiler backends (bytecode / KQL / YARA-L).
- **Phase 3** — The standalone Quarkus agent with connectors (REST, Kafka, OTLP, Syslog) and sinks (Sentinel, SecOps, Kafka, webhook…).
- **V2** — Control plane, multi-tenant SaaS, web console.
