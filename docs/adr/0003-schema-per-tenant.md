# ADR-0003: Schema-per-tenant isolation

## Status
Accepted (Phase 0)

## Context
A core banking platform holds multiple tenants' customer funds records. Isolation
must be strong by construction, and a defect must not leak one tenant's data into
another's.

## Decision
Each tenant gets its own PostgreSQL schema containing the full table set. A shared
`catalog` schema holds global metadata and the tenant registry. Connection routing
selects the tenant schema per request from validated tenant context at the edge.

## Consequences
Strong isolation; simple per-tenant backup, export, and (eventually) per-tenant
restore. The cost is migration fan-out: a new module migration must roll across every
tenant schema, and provisioning a tenant requires DDL (handled by the control plane,
see ADR-0009; mechanics in ADR-0010).
