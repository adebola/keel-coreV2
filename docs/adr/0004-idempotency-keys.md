# ADR-0004: Idempotency key convention

## Status
Accepted (Phase 0)

## Context
At-least-once delivery and client retries must never double-post to the ledger.

## Decision
Every state-changing command carries a client-supplied idempotency key. The key, a
hash of the request, and the outcome are stored in the SAME transaction as the effect
they protect. A replay with a matching key returns the stored outcome; a replay with
the same key but a different request hash is rejected as a conflict. Keys are scoped
per tenant and endpoint.

## Consequences
Writes are safe to retry. Storage cost for the key table (pruned per retention
policy). Clients must generate and resend stable keys.
