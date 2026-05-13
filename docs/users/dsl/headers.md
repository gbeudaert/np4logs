---
layout: default
title: Headers
parent: DSL Reference
nav_order: 1
---

# Headers

A `header` declaration defines the **typed schema** of a log stream entering a pipeline. It is the DSL equivalent of a struct or record type — every field used in `table`, `action`, or `sequence` constructs must be declared in a header first.

---

## Syntax

```text
header <Name> [: <schema_library>.<class>] {
  // Option 1 — use fields from the schema library
  use: { field1, field2, field3.nested };

  // Option 2 — declare custom fields inline
  field <field_name>: <type> [@pii] [= <default>];

  // Both can be mixed
}
```

---

## Using OCSF schemas (recommended)

The NP4Logs header library ships with all [OCSF v1.3+](https://schema.ocsf.io/) event classes. Extend one to inherit its full typed schema:

```text
header AuthLog : ocsf.authentication {
  // Only list the fields your rule needs — unused fields are optimized away
  use: {
    time,
    activity_id,
    src_endpoint.ip,
    user.email,
    status
  };
}
```

Available OCSF namespaces:

| Namespace | Event classes |
|---|---|
| `ocsf.authentication` | Authentication (3002) |
| `ocsf.network_activity` | Network Activity (4001) |
| `ocsf.file_activity` | File System Activity (1001) |
| `ocsf.process_activity` | Process Activity (1007) |
| `ocsf.dns_activity` | DNS Activity (4003) |
| `ocsf.http_activity` | HTTP Activity (4002) |
| `ocsf.finding` | Security Finding (2001) |
| `ocsf.vulnerability_finding` | Vulnerability Finding (2002) |

The full list mirrors OCSF v1.3 event classes. See [schema.ocsf.io](https://schema.ocsf.io/) for the complete reference.

---

## Using ECS schemas

For Elastic-ecosystem environments:

```text
header WinAuthLog : ecs.authentication {
  use: {
    "@timestamp",
    event.action,
    source.ip,
    user.name,
    event.outcome
  };
}
```

---

## Using OpenTelemetry schemas

For OTLP-native applications:

```text
header AppLog : otel.log {
  use: {
    timeUnixNano,
    severityText,
    body,
    traceId,
    spanId,
    attributes.http.method,
    attributes.http.status_code
  };
}
```

---

## Custom fields

Define fields not covered by a standard schema:

```text
header CustomLog {
  field event_type:  enum(Login, Logout, Failure, Lockout);
  field source_ip:   ipv4;
  field user_email:  string(320) @pii;  // @pii marks this for GDPR enforcement
  field timestamp:   timestamp;
  field retry_count: counter;
}
```

---

## PII annotation

Fields that contain personally identifiable information must be annotated with `@pii`. The compiler statically verifies that **no `@pii` field reaches a sink** without passing through one of the privacy actions: `hash`, `redact`, `truncate`, or `geo_drop`.

```text
field user_email: string(320) @pii;
field user_ip:    ipv4         @pii;
```

If a rule declares `targets: [sentinel, secops]` but a `@pii` field is not transformed before the SIEM sink, compilation fails with `E-GDPR-001: PII field 'user_email' may reach sink 'sentinel' without transformation`.

---

## Accessing nested fields

Use dot notation for nested fields:

```text
table check_ip {
  key = { AuthLog.src_endpoint.ip: exact };
  ...
}
```

OCSF nested objects (e.g., `src_endpoint.ip`, `user.email`) are fully supported.

---

## Multiple headers in one file

A single `.lp` file can declare multiple headers, useful for rules that correlate different log types:

```text
header AuthLog   : ocsf.authentication { use: { time, activity_id, src_endpoint.ip }; }
header NetworkLog: ocsf.network_activity { use: { time, connection.src.ip, connection.dst.port }; }

// A sequence can then correlate events from both headers
```

---

## Reference

| Field annotation | Effect |
|---|---|
| `@pii` | Marks field as personally identifiable; compiler enforces transformation before any sink |
| `@optional` | Field may be absent at runtime; compiler allows `Optional`-style access |
| `@indexed` | Hint to runtime: build a hash index on this field for faster table lookups |
