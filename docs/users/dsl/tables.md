---
layout: default
title: Tables & Actions
parent: DSL Reference
nav_order: 3
---

# Tables & Actions

A `table` is a **prioritized set of match conditions** that maps to a named `action`. When a log enters the table, NP4Logs evaluates entries in priority order (highest first) and executes the action of the first match. This is semantically identical to an [OpenFlow flow table](https://opennetworking.org/software-defined-standards/specifications/).

---

## Table syntax

```text
table <name> {
  key      = { <header>.<field>: <match_kind> [, ...] };
  actions  = { <action1>; <action2>; ... };
  priority = <integer>;
  [table_miss = forward | drop | escalate;]
  [idle_timeout  = <duration>;]  // runtime-only
  [hard_timeout  = <duration>;]  // runtime-only
}
```

---

## Match kinds

| Kind | Description | Example |
|---|---|---|
| `exact` | Exact equality match | `activity_id: exact` |
| `ternary` | Wildcard match (0, 1, or don't-care per bit for IPs; glob for strings) | `user.name: ternary` |
| `lpm` | Longest prefix match — for IP addresses and CIDR ranges | `src_endpoint.ip: lpm` |
| `regex` | Regular expression match — for string fields | `user_agent: regex` |

```text
table classify_request {
  key = {
    AuthLog.src_endpoint.ip: lpm,      // CIDR match
    AuthLog.activity_id:     exact,    // exact enum match
    AuthLog.user.email:      regex     // regex on email domain
  };
  actions  = { block; allow; track };
  priority = 200;
  table_miss = forward;
}
```

When multiple key fields are declared, **all fields must match** (implicit AND).

---

## Table-miss

The `table_miss` directive controls what happens when a log doesn't match any entry in the table:

| Value | Behavior |
|---|---|
| `forward` (default) | Pass the log to the next stage of the pipeline unchanged. |
| `drop` | Discard the log silently. A `np4logs.table.miss` metric counter is incremented. |
| `escalate` | Send the log to the control plane (V2) for dynamic rule generation. In standalone mode, falls back to `forward`. |

{: .important }
**Never use `drop` as the default table-miss without considering the auditability impact.** Dropped logs are invisible to your SIEM. Consider using a `dead_letter` sink instead to preserve visibility.

---

## Timeouts (runtime-only)

```text
table ad_hoc_investigation {
  key      = { AuthLog.src_endpoint.ip: exact };
  actions  = { mirror_to_incident };
  priority = 500;
  hard_timeout = 4h;   // rule is automatically removed after 4 hours
}
```

| Timeout | Semantics |
|---|---|
| `idle_timeout` | Rule is removed if no log matched it within the specified duration. |
| `hard_timeout` | Rule is removed exactly `duration` after it was installed, regardless of matches. |

Timeouts are **runtime-only**. In compiler-only mode, the equivalent is a TTL-based rule lifecycle configured in the SIEM API — the compiler emits a warning and attempts a best-effort mapping.

---

## Action syntax

Actions are named blocks of statements executed when a table match fires.

```text
action <name>([<param>: <HeaderType> [, ...]]) {
  <statement>;
  <statement>;
  ...
}
```

### Available statements

#### `emit alert` — generate a SIEM alert

```text
action raise_alert(log: AuthLog) {
  emit alert {
    severity:    high;        // critical | high | medium | low | info
    title:       "Brute-force detected";
    description: "Source IP ${log.src_endpoint.ip} succeeded after 3 failures";
    entities: {
      ip:   log.src_endpoint.ip;
      user: log.user.email;
    };
    mitre: { tactic: "TA0006"; technique: "T1110"; };
  };
}
```

#### `drop` — discard the log

```text
action discard_healthcheck(log: AppLog) {
  drop;
}
```

#### `mirror` — copy to an additional sink

```text
action investigate(log: AuthLog) {
  mirror to sink "incident_realtime";
  mirror to sink "sentinel";
}
```

The original log continues through the pipeline; `mirror` is additive.

#### `hash` — pseudonymize a field (GDPR)

```text
action anonymize(log: AuthLog) {
  hash(log.user.email,   algorithm: blake3);
  hash(log.src_endpoint.ip, algorithm: blake3);
}
```

The field is replaced with its BLAKE3 (default) or SHA-256 hex digest. The original value is not stored.

#### `redact` — remove a field entirely

```text
action redact_pii(log: AuthLog) {
  redact(log.user.email);
}
```

#### `truncate` — partially anonymize

```text
action truncate_ip(log: AuthLog) {
  truncate(log.src_endpoint.ip, prefix_len: 24);  // 192.168.1.x → 192.168.1.0
}
```

#### `geo_drop` — remove geolocation data

```text
action drop_precise_geo(log: AppLog) {
  geo_drop(log.location, precision: city);  // keep city, drop lat/lon
}
```

#### `register.update` — update register state

```text
action count_failure(log: AuthLog) {
  login_failures.update(log.src_endpoint.ip, fn(s) => { s.count = s.count + 1; });
}
```

#### `extern` — call an external function (runtime-only)

```text
action enrich_ip(log: AuthLog) {
  extern("ip_reputation", args: { ip: log.src_endpoint.ip }, into: log.threat_score);
}
```

`extern` calls a WASM module (Chicory sandbox) registered in the agent configuration. **Runtime-only**: not compilable to SIEM targets.

---

## Priority and conflict detection

Higher priority values are evaluated first. When two table entries could match the same log with different actions, the compiler emits warning `W-PRIORITY-001: Potential shadowing between entries at priority 100 and 90`.

```text
table example {
  key      = { AuthLog.activity_id: exact };
  actions  = { high_action; low_action };
  priority = 100;   // evaluated before priority 50
}
```

In case of a tie (same priority, same table), the **first-declared entry wins**, with a compile-time warning.
