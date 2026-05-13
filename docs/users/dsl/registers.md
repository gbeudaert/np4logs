---
layout: default
title: Registers
parent: DSL Reference
nav_order: 2
---

# Registers

A `register` is **stateful shared memory** keyed on a log field and bounded by a time window. It enables stateful detection patterns that require memory across multiple log events — counting failures, tracking sequences, computing thresholds.

The concept is borrowed from [P4 registers](https://p4.org/), extended with a temporal window.

---

## Syntax

```text
register <name> {
  key:    <header>.<field>;          // grouping key (one field)
  value:  <type>;                    // stored state
  window: <duration>;                // how long to keep the state
  eviction: lru | ttl;               // eviction policy (default: ttl)
}
```

---

## Example — failure counter

```text
register login_failures {
  key:    AuthLog.src_endpoint.ip;
  value:  record { count: counter; first_seen: timestamp; };
  window: 60s;
}
```

This register groups state by source IP. For every distinct IP, it stores a counter and a timestamp, and automatically evicts entries that have been idle for more than 60 seconds.

---

## Accessing a register in an action

```text
action track_failure(log: AuthLog) {
  login_failures.update(log.src_endpoint.ip, fn(state) => {
    state.count = state.count + 1;
    state.first_seen = coalesce(state.first_seen, log.time);
  });
}

action check_threshold(log: AuthLog) {
  if (login_failures.get(log.src_endpoint.ip).count >= 5) {
    emit alert {
      severity: high;
      title:    "Too many failures from same IP";
      entities: { ip: log.src_endpoint.ip };
    };
  }
}
```

---

## Value types

The `value` field supports any DSL type, including compound records:

```text
// Simple counter
value: counter;

// Compound record
value: record {
  fail_count:  counter;
  last_seen:   timestamp;
  user_agents: list<string(256)>;
};
```

---

## Duration format

```text
window: 30s;     // 30 seconds
window: 5m;      // 5 minutes
window: 1h;      // 1 hour
window: 24h;     // 24 hours
window: 7d;      // 7 days
```

Fractional durations are not supported. Use the smallest unit that covers your requirement.

---

## Eviction policies

| Policy | Behavior |
|---|---|
| `ttl` (default) | Entry is evicted after `window` of **inactivity** (no writes or reads). |
| `lru` | Entry is evicted when the register is full; least recently used entry is removed first. |

For sequences, `ttl` is almost always correct. Use `lru` only when you have a strict bound on memory and can tolerate losing less-recently-seen state.

---

## Portability

| Target | Support | Notes |
|---|---|---|
| **Runtime** | ✅ Full | Implemented with Caffeine sharded cache. |
| **Sentinel (KQL)** | ⚠️ Partial | Emulated via `summarize` aggregation; no true per-key stateful update across events. Semantics may differ for high-frequency keys. |
| **SecOps (YARA-L)** | ⚠️ Partial | Emulated via multi-event `match` window. Supports counting patterns but not arbitrary state mutations. |

{: .warning }
If your rule requires a register and you declare `targets: [sentinel, secops]`, the compiler emits a warning: `W-REGISTER-001: Register 'login_failures' compiled with limited semantics on SIEM targets. Verify parity on your dataset.`

For rules that require precise stateful semantics, use `targets: [runtime]` only.

---

## Multiple registers per rule

A rule can declare and use multiple registers:

```text
register ip_failures    { key: AuthLog.src_endpoint.ip;  value: counter; window: 60s; }
register user_failures  { key: AuthLog.user.email;        value: counter; window: 5m;  }

// Alert only when BOTH the IP and the user have exceeded their threshold
```

---

## Runtime note

At runtime (Phase 3), registers are sharded by the hash of the key across Vert.x event-loop threads, so logs sharing the same key are always processed serially — register access is lock-free.
