# ADR-0001: Event distribution via the transactional outbox

## Status
Accepted (Phase 0)

## Context
A state change must both persist to PostgreSQL and publish to Redpanda. Doing these
as two separate writes is the dual-write problem: a crash between them leaves the
event either lost (DB committed, publish failed) or ghosted (published, DB rolled
back). For a ledger, neither is acceptable.

## Decision
Write the domain event and an `outbox` row in the SAME database transaction. A relay
polls unsent outbox rows, publishes them to Redpanda, and marks them sent. Delivery
is at-least-once; consumers are idempotent and deduplicate on `eventId`. The outbox
table lives inside each tenant schema alongside the data it records.

## Consequences
No lost or ghost events. Publication is eventually consistent (relay latency).
Consumers must tolerate duplicates and out-of-order arrival within the documented
ordering guarantees. The relay is a piece of infrastructure to operate and monitor.
