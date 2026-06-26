# ADR-0009: Tenant admin as a control-plane service

## Status
Accepted (Phase 1)

## Context
Tenant lifecycle (create, suspend, close) had no explicit owner - it was implied
by "operator console" and the catalog-schema tenant registry, neither of which is
a service.

## Decision
Tenant admin is the CONTROL PLANE and gets its own deployable (`tenant-admin-app`),
separate from the data plane (`core-financial-app`).

Reasons: it has its own domain (Tenant lifecycle), its own data (the registry in
the shared catalog schema, outside any tenant schema), and - decisively - it
requires DDL and Keycloak-admin privileges to provision tenants. Keeping it
separate lets the data plane run least-privilege (no DDL, no cross-tenant access).
It shares no transaction with the data plane, so the split adds no distributed-
transaction complexity.

The data plane does NOT depend on the `tenant` module: it reads validated tenant
context at the edge and reacts to `tenant.*` events. ArchUnit enforces this.

## Consequences
One extra deployable; a clean control/data-plane boundary; least-privilege data
plane. Provisioning is a multi-system saga (see ADR-0010).
