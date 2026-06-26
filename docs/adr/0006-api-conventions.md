# ADR-0006: API conventions

## Status
Accepted (Phase 0)

## Context
External, tenant-facing APIs need to be consistent, predictable, and evolvable, and
the integration experience is core to the "launch in 30 days" pitch.

## Decision
REST over JSON. Errors use RFC 7807 `application/problem+json`. Pagination is
cursor-based, never offset over append-only data. Versioning is explicit in the path
(`/v1`). Every request carries `X-Request-Id`, propagated into logs and traces. An
OpenAPI document is published. These are embodied in the `keel-api-conventions`
module (`RequestIdFilter`, `PageResponse`, problem-detail helpers). See also ADR-0008
(serialisation by surface).

## Consequences
Predictable integration and low onboarding friction for tenant developers.
Conventions are enforced in one shared module rather than re-decided per service.
