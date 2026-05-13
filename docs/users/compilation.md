---
layout: default
title: Compilation Targets
nav_order: 6
---

# Compilation Targets

The NP4Logs compiler (Phase 2) will take a `.lp` rule file as input and produce three outputs simultaneously: **JVM bytecode** (for the NP4Logs runtime), **KQL + DCR** (for Microsoft Sentinel), and **YARA-L 2.0** (for Google SecOps).

{: .note }
The compiler backends are **planned for Phase 2**. This page documents the intended capability matrix — it is a specification, not a description of currently available functionality.

---

## Declaring compilation targets

In the `meta` block of your rule, declare which targets you want:

```text
meta {
  id:      "auth-001-bruteforce";
  targets: [sentinel, secops, runtime];  // all three
  // or
  targets: [runtime];                    // runtime-only
  // or
  targets: [sentinel, secops];           // SIEM-only, no runtime
}
```

---

## Capability matrix

| DSL construct | Runtime | Sentinel (KQL) | SecOps (YARA-L 2.0) |
|---|---|---|---|
| `exact` field match | ✅ | ✅ | ✅ |
| `regex` field match | ✅ | ✅ | ✅ |
| `lpm` (CIDR) match | ✅ | ✅ | ✅ |
| Reference list lookups | ✅ | ✅ `watchlist` | ✅ `%reference_list` |
| Simple aggregation (`count`, `sum`) | ✅ | ✅ `summarize` | ✅ `outcome` |
| Multi-event correlation | ✅ | ✅ `join` | ✅ `match` section |
| Time window (≤ 7 days) | ✅ | ✅ | ✅ |
| Time window (> 7 days) | ✅ | ⚠️ Scheduled rule only | ⚠️ Max 14 days (composite) |
| Ordered sequence (`A then B`) | ✅ | ⚠️ `make_list` emulation | ✅ native |
| Sub-second window (`< 60s`) | ✅ | 🔴 | 🔴 |
| Stateful registers | ✅ | ⚠️ stateless emulation | ⚠️ limited multi-event |
| `drop` action | ✅ | ✅ DCR ingestion | ✅ data pipeline |
| `hash` / `redact` / `truncate` | ✅ | ✅ DCR transform | ⚠️ parser custom |
| `mirror` action | ✅ | 🔴 | 🔴 |
| `throttle` / rate limit | ✅ | 🔴 | 🔴 |
| `extern` function call | ✅ | 🔴 | 🔴 |

**Legend**: ✅ native equivalent · ⚠️ emulation with documented differences · 🔴 not supported

---

## Parity guarantee

For rules targeting both Sentinel and SecOps (`targets: [sentinel, secops]`), the compiler verifies that both outputs produce equivalent alerts on a reference dataset. A rule is only marked `parity-verified` once this check passes.

Some constructs are **runtime-only** — the compiler refuses to compile them toward SIEM targets and explains why. There are no silent degradations.

---

## SIEM limits

| Platform | Limit | Compiler mitigation |
|---|---|---|
| Sentinel NRT rules | 50 max | Auto-factorize similar rules; downgrade to Scheduled when needed |
| SecOps single-event | 1,000 (Standard), more on higher tiers | Factorization |
| SecOps multi-event | 75 / 125 / 200 by tier | Factorization + tier warning |
