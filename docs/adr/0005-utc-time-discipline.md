# ADR-0005: UTC time discipline

## Status
Accepted (Phase 0)

## Context
Mixed time zones are a classic source of reconciliation and audit defects.

## Decision
All persisted and transported timestamps are UTC `Instant`; database columns are
`timestamptz`. Conversion to `Africa/Lagos` (or any local zone) happens only at
display edges. The OTel agent and containers run with `-Duser.timezone=UTC`.

## Consequences
Unambiguous ordering and audit. Presentation layers own localisation. No "what zone
is this?" ambiguity in events, logs, or the ledger.
