---
layout: home
title: Home
nav_order: 1
---

# NP4Logs

**NP4Logs is a programmable log pipeline — a software OpenFlow switch for logs.**

Write detection rules once in a formal DSL, compile them simultaneously to Microsoft Sentinel (KQL/DCR) and Google SecOps (YARA-L 2.0), and optionally execute them at line-rate with sub-second latency.

---

## Current status — Phase 1

{: .important }
NP4Logs is in early development. **Phase 1 is the foundational layer**: the DSL type system, the AST/IR that all compilers and the runtime depend on, and the Sigma rule importer.

| Module | Status | Description |
|---|---|---|
| `np4logs-core` | 🚧 In progress | Base types: `FieldPath`, `FieldType`, `LogPacket`, `TrailStep`, `FieldOp`… |
| `np4logs-dsl` | 🚧 In progress | DSL AST and IR — the contract between the parser and all backends |
| `np4logs-importer-sigma` | 🚧 In progress | Sigma YAML → `NP4LogsProgram` AST |
| `np4logs-compiler-*` | 📋 Planned (Phase 2) | Parser (ANTLR4) + backends: bytecode, KQL, YARA-L |
| `np4logs-agent` | 📋 Planned (Phase 3) | Quarkus runtime agent with connectors and sinks |

---

## What you can do today

- **Read the DSL specification** to understand the language and its constructs.
- **Use the Sigma importer** (`SigmaImporter` Java API) to convert Sigma YAML rules to `NP4LogsProgram` AST.
- **Work with the DSL types** (`np4logs-dsl` / `np4logs-core`) to build your own tooling on top of the AST.

---

## Why NP4Logs?

Today's SIEM architectures force a choice between:
- **Portability** (Sigma) — but no runtime, no state, no formal guarantees
- **Native SIEM** (KQL, YARA-L) — but vendor lock-in, rule caps, no cross-SIEM parity

NP4Logs solves both with a **formal DSL** that compiles to multiple targets and optionally executes natively.

---

## Quick navigation

| I want to… | Go to |
|---|---|
| Understand the core concepts | [Core Concepts](getting-started/concepts) |
| Learn the DSL language | [DSL Reference](dsl/) |
| Import Sigma rules today | [Sigma Import](sigma-import) |

---

## License

NP4Logs is open source under **[AGPLv3](https://www.gnu.org/licenses/agpl-3.0.html)**.
