# ADR-0008: Serialisation and transport by surface

## Status
Accepted (Phase 1)

## Context
There is no single "project transport". Different surfaces have different needs,
and the modular monolith means most inter-module calls are in-process anyway.

## Decision
- **External / tenant-facing APIs:** JSON over REST + OpenAPI. Adoption and
  debuggability outweigh wire efficiency. Protobuf here would harm integration.
- **Event store:** JSON (JSONB in PostgreSQL). Queryable and human-readable for
  audit and reconciliation - non-negotiable for a ledger.
- **Event bus (Redpanda):** JSON now, with schema *discipline* (versioned types,
  additive-only evolution, upcasting). Move to a schema registry (Avro is more
  idiomatic for event streams than protobuf) only when volume / cross-language
  consumers justify it.
- **Java <-> Python AI boundary:** the one place protobuf/gRPC is appropriate -
  a typed cross-language contract. Optional in Phase 1 (fraud is shadow-mode).

## Consequences
Schema discipline is required from day one regardless of format. The format can
change per surface without rewriting consumers.
