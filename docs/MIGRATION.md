# Relational-to-MongoDB Migration / Coexistence Strategy

## Current state

BiteExpress is described as a multi-instance monolith using relational databases, with some synchronization already present. The goal is to improve reliability/performance first and move toward cloud-native/global operation over the longer term.

## Target boundary

The first MongoDB boundary should be restaurant discovery, not the entire BiteExpress platform.

```text
Relational system
     |
     | CDC / synchronization
     v
MongoDB discovery read model
     |
     v
Spring Boot Restaurant Discovery API
     |
     v
Consumer apps/web
```

## Migration stages

### Stage 1 — Observe

Profile the existing restaurant read/write patterns, data ownership and consistency requirements.

### Stage 2 — Model

Create the MongoDB aggregate and indexes. Validate the model with representative queries.

### Stage 3 — Backfill

Load the historical restaurant dataset into MongoDB. Compare record counts, IDs and important business fields.

### Stage 4 — Synchronize

Use CDC where possible. Temporary dual writes can be considered when application ownership makes CDC impractical, but partial-failure handling must be explicit.

### Stage 5 — Shadow/read comparison

Run MongoDB queries alongside the existing path without changing the user-visible response. Compare:

- correctness
- result counts
- latency
- empty-result rate
- error rate

### Stage 6 — Gradual traffic

Move 1%, then 5%, 25%, 50%, etc., while monitoring SLOs and database health.

### Stage 7 — Ownership

Once MongoDB is trusted, make the discovery service the owner of its data boundary.

### Stage 8 — Retire legacy read path

Only after a defined rollback window and operational validation.

## CDC vs dual write

### CDC

Advantages:

- keeps migration logic outside the request path
- captures existing relational changes
- supports replay/backfill patterns

Trade-offs:

- eventual consistency
- ordering/replay considerations
- additional infrastructure

### Dual write

Advantages:

- easy to understand
- direct from application write path

Trade-offs:

- partial failure between stores
- retry/idempotency complexity
- difficult correctness guarantees without an outbox or equivalent pattern

For a production migration, CDC/outbox-style change propagation is preferred over an unprotected dual write.

## Rollback

During gradual migration, keep the relational discovery path available until:

- MongoDB correctness is established
- latency is acceptable
- failure behavior is understood
- synchronization lag is within an agreed threshold

A feature flag or traffic-routing layer should control the percentage of traffic using the MongoDB path.
