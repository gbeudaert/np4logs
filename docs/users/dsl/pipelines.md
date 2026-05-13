---
layout: default
title: Pipelines & Sequences
parent: DSL Reference
nav_order: 4
---

# Pipelines & Sequences

A `pipeline` is the top-level composition unit: it declares the **ordered sequence of processing steps** that a log stream undergoes. A `sequence` is a special step inside a pipeline that detects **temporal patterns** (Complex Event Processing).

---

## Pipeline syntax

```text
pipeline <name>(input <HeaderType> as <var>) {
  <pipeline_statement>;
  <pipeline_statement>;
  ...
}
```

A pipeline must declare exactly one input header. Multiple pipelines can exist in a single file; they are associated with headers by type matching.

---

## Pipeline statements

### `apply(table_name)` — apply a table

Execute the named table against the current log. If a match is found, the corresponding action runs. Control then passes to the next pipeline statement.

```text
pipeline auth_detect(input AuthLog as log) {
  apply(pre_filter);    // fast-path: drop noise first
  apply(classify_auth); // classify the remaining logs
}
```

### `sequence(...)` — detect temporal patterns

Detect an ordered sequence of events within a time window, grouped by a key.

```text
pipeline auth_detect(input AuthLog as log) {
  apply(classify_auth);

  sequence(
    [log.activity_id == AuthFailure] then
    [log.activity_id == AuthFailure] then
    [log.activity_id == AuthSuccess]
    within 60s
    by log.src_endpoint.ip
    => raise_brute_force(log)
  );
}
```

### `if (condition) { ... } [else { ... }]` — conditional branching

```text
pipeline auth_detect(input AuthLog as log) {
  apply(classify_auth);

  if (log.src_endpoint.ip in "10.0.0.0/8") {
    apply(internal_rules);
  } else {
    apply(external_rules);
  }
}
```

Conditions support:
- Field comparisons: `==`, `!=`, `<`, `>`, `<=`, `>=`
- `in` operator for CIDR ranges and string lists
- Boolean operators: `&&`, `||`, `!`

---

## Sequence syntax

```text
sequence(
  <event_pattern> then
  <event_pattern> then
  ...
  within <duration>
  by <header>.<field>
  => <action>(<var>)
);
```

### Event patterns

Each pattern is a boolean predicate on the log variable, enclosed in `[...]`:

```text
[log.activity_id == AuthFailure]
[log.activity_id == AuthFailure && log.status == "account_locked"]
[log.src_endpoint.ip != "127.0.0.1"]
```

### `within` — time window

The entire sequence must complete within this duration:

```text
within 60s    // sequence must complete in 60 seconds
within 5m     // sequence must complete in 5 minutes
```

### `by` — grouping key

All events in the sequence must share the same value for this field:

```text
by log.src_endpoint.ip     // group by source IP
by log.user.email          // group by user
```

### `=>` — action to fire on completion

```text
=> raise_brute_force(log)
```

The log variable `log` refers to the **last event** in the sequence. Use the action's register access to retrieve state about earlier events.

---

## Example — full brute-force detection pipeline

```text
meta {
  id:       "auth-001-bruteforce";
  version:  "1.2.0";
  severity: high;
  mitre: { tactic: "TA0006"; technique: "T1110"; };
  targets:  [sentinel, secops, runtime];
}

header AuthLog : ocsf.authentication {
  use: { time, activity_id, src_endpoint.ip, user.email, status };
}

register login_state {
  key:    AuthLog.src_endpoint.ip;
  value:  record { fail_count: counter; first_ts: timestamp; };
  window: 60s;
}

table classify_auth {
  key      = { AuthLog.activity_id: exact };
  actions  = { track_failure; raise_brute_force; pass_through };
  priority = 100;
  table_miss = forward;
}

pipeline auth_detect(input AuthLog as log) {
  apply(classify_auth);

  sequence(
    [log.activity_id == AuthFailure] then
    [log.activity_id == AuthFailure] then
    [log.activity_id == AuthFailure] then
    [log.activity_id == AuthSuccess]
    within 60s
    by log.src_endpoint.ip
    => raise_brute_force(log)
  );
}

action track_failure(log: AuthLog) {
  login_state.update(log.src_endpoint.ip, fn(s) => {
    s.fail_count = s.fail_count + 1;
    s.first_ts   = coalesce(s.first_ts, log.time);
  });
}

action raise_brute_force(log: AuthLog) {
  emit alert {
    severity: high;
    title:    "Brute-force succeeded";
    entities: {
      ip:   log.src_endpoint.ip;
      user: log.user.email;
    };
  };
  mirror to sink "incident_realtime";
}
```

---

## Portability of sequences

| Feature | Runtime | Sentinel | SecOps |
|---|---|---|---|
| Ordered sequence (`A then B then C`) | ✅ | ⚠️ Emulated via `make_list` + KQL | ✅ Via `$e1.ts < $e2.ts` |
| Unordered pattern set (A and B, any order) | ✅ | ✅ | ✅ |
| Sub-second window (`within 1s`) | ✅ | 🔴 min 2 min | 🔴 min 1 min |
| Window > 7 days | ✅ | ⚠️ Requires Scheduled rule | ⚠️ Max 14 days (composite) |
| Sliding window | ✅ | ⚠️ Custom KQL | ✅ |

{: .warning }
Sub-second sequences are **runtime-only**. Declaring `targets: [sentinel, secops]` on a rule with `within 1s` (or any window below the SIEM minimum evaluation interval) causes a compile error.

---

## Multiple pipelines

A rule file can declare multiple pipelines for different log types:

```text
pipeline auth_pipeline(input AuthLog as log) {
  apply(classify_auth);
  sequence(...);
}

pipeline network_pipeline(input NetworkLog as log) {
  apply(classify_network);
}
```

The agent automatically routes incoming logs to the correct pipeline based on the header type matched during parsing.
