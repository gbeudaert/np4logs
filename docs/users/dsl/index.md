---
layout: default
title: DSL Reference
nav_order: 3
has_children: true
---

# DSL Reference

The NP4Logs DSL is a declarative language for writing detection and transformation rules for log pipelines. It is inspired by [P4](https://p4.org/) and [OpenFlow](https://opennetworking.org/software-defined-standards/specifications/).

Rule files use the `.lp` extension. The DSL is currently represented as an AST in the `np4logs-dsl` module — the compiler (Phase 2) will parse `.lp` files using an ANTLR4 grammar.

---

## Language overview

A `.lp` file is a sequence of top-level declarations. The order of declarations within a file does not matter — the compiler resolves dependencies automatically.

```text
// Optional metadata block
meta {
  id:          "rule-id";          // unique identifier (kebab-case)
  version:     "1.0.0";            // semantic version
  author:      "soc@example.com";
  severity:    high;               // critical | high | medium | low | info
  description: "Human-readable description";
  mitre: {
    tactic:    "TA0006";           // MITRE ATT&CK tactic
    technique: "T1110";            // MITRE ATT&CK technique
  };
  targets: [sentinel, secops, runtime];  // compilation targets
}

// 7 constructs
header   ...  // Typed log schema
register ...  // Stateful shared memory
table    ...  // Match-action rules
action   ...  // Effects (emit alert, drop, hash…)
pipeline ...  // Processing composition
sequence ...  // Temporal CEP patterns (inline in pipeline)
policy   ...  // Cross-cutting policies
```

---

## Type system

All fields in a `header` are strongly typed. The compiler rejects any rule that uses a field with the wrong type.

| DSL type | Description |
|---|---|
| `timestamp` | Nanosecond-precision instant |
| `ipv4` | IPv4 address |
| `ipv6` | IPv6 address |
| `string(N)` | Bounded UTF-8 string (max N chars) |
| `string` | Unbounded UTF-8 string |
| `counter` | Non-negative integer, monotonically increasing |
| `int` | Signed 64-bit integer |
| `float` | IEEE 754 double |
| `bool` | Boolean |
| `enum(...)` | Named enumeration |
| `ipv4_prefix` | CIDR block |
| `record { ... }` | Structured sub-record |
| `list<T>` | Ordered list of T |

---

## Constructs at a glance

| Construct | Purpose | Page |
|---|---|---|
| `header` | Typed schema for incoming logs | [Headers](headers) |
| `register` | Stateful shared memory with time window | [Registers](registers) |
| `table` + `action` | Match-action rules with priority | [Tables & Actions](tables) |
| `pipeline` + `sequence` | Processing composition and CEP patterns | [Pipelines & Sequences](pipelines) |
| `policy` | Cross-cutting policies (GDPR, quotas) | [Policies](policies) |

---

## Portability markers

| Marker | Meaning |
|---|---|
| ✅ **portable** | Works on all three targets (runtime, Sentinel, SecOps) |
| ⚠️ **partial** | Works, but with documented semantic differences between SIEM targets |
| 🔴 **runtime-only** | Cannot be expressed in any SIEM; requires the NP4Logs runtime |
