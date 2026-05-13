---
layout: default
title: Policies
parent: DSL Reference
nav_order: 5
---

# Policies

A `policy` is a **cross-cutting rule** applied to all logs in a pipeline, independent of which tables or sequences match. Policies are the primary mechanism for enforcing GDPR, NIS2, and other compliance requirements.

---

## Syntax

```text
policy <name> {
  apply_to:    all | <pipeline_name> | [<pipeline1>, <pipeline2>];
  description: "Human-readable description";
  rules: {
    <statement>;
    <statement>;
    ...
  };
}
```

---

## Example — GDPR anonymization policy

```text
policy gdpr_eu {
  apply_to:    all;
  description: "Hash emails and truncate IPs for EU-hosted agents — GDPR Art. 25";
  rules: {
    hash(AuthLog.user.email,      algorithm: blake3);
    truncate(AuthLog.src_endpoint.ip, prefix_len: 24);
    geo_drop(AuthLog.location,    precision: city);
  };
}
```

This policy is applied to every log processed by every pipeline in the file, before the log reaches any sink. The compiler verifies that after this policy runs, no `@pii` field is exposed to external sinks.

---

## Applying to specific pipelines

```text
policy eu_only {
  apply_to: [auth_pipeline, network_pipeline];
  rules: {
    hash(AuthLog.user.email, algorithm: blake3);
  };
}

policy us_policy {
  apply_to: [us_auth_pipeline];
  rules: {
    truncate(AuthLog.src_endpoint.ip, prefix_len: 16);
  };
}
```

---

## Policy execution order

Policies run **before** the pipeline statements (tables and sequences). Within a single pipeline, policies are applied in declaration order. The typical order is:

```
1. Policies (GDPR, quotas)
2. Pipeline apply(table) statements
3. Sequences
4. Emit to sinks
```

---

## Quota policies

Policies can enforce throughput limits per log source or per key:

```text
policy rate_limit {
  apply_to: all;
  rules: {
    throttle(by: AuthLog.src_endpoint.ip, max: 1000, per: 1s, action: drop);
  };
}
```

| Parameter | Description |
|---|---|
| `by` | Field to use as the throttle key |
| `max` | Maximum number of logs per time unit |
| `per` | Time unit (e.g., `1s`, `1m`) |
| `action` | What to do when the limit is exceeded: `drop` or `sample` |

---

## Static verification of PII invariants

The compiler enforces PII invariants at **compile time**, not at runtime. When a field is annotated `@pii` in a header, the compiler traces all code paths from that field to all sinks.

If a path exists where a `@pii` field reaches a sink without transformation:

```
ERROR E-GDPR-001: Field 'AuthLog.user.email' (@pii) can reach sink 'sentinel'
                  without transformation.
                  Add hash(), redact(), or truncate() in a policy or action.
```

This guarantee is **independent of operating mode** — it applies in compiler-only mode as well, since the transformation must be encoded in the KQL/YARA-L output.

---

## Available policy statements

| Statement | Description | Portability |
|---|---|---|
| `hash(field, algorithm: blake3\|sha256)` | Replace field with cryptographic hash | ✅ portable |
| `redact(field)` | Remove field entirely | ✅ portable |
| `truncate(field, prefix_len: N)` | Keep only first N bits/chars | ✅ portable |
| `geo_drop(field, precision: city\|country)` | Remove sub-city geolocation | ✅ portable |
| `throttle(by, max, per, action)` | Rate-limit logs by key | 🔴 runtime-only |

---

## Portability

All standard GDPR transformation statements (`hash`, `redact`, `truncate`, `geo_drop`) are **portable**: they compile to KQL ingestion-time transformations (via DCR transformation rules in Sentinel) and to YARA-L parser transformations in SecOps.

`throttle` is **runtime-only** — there is no equivalent in SIEM ingestion pipelines.

---

## Policy inheritance

When using the control plane (V2), tenant-level policies can be inherited by all workspaces. This means a single GDPR policy defined at the tenant level is automatically applied to all rules across all workspaces, without needing to declare it in each `.lp` file.

Individual `.lp` files may declare **additional** policies; they are merged with inherited policies at compile time.
