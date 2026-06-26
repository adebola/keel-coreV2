# ADR-0010: Multi-tenant schema migration

## Status
Accepted (Phase 1)

## Context
Schema-per-tenant (ADR-0003) means each tenant has its own schema carrying the full
data-plane table set, plus a singleton `catalog` schema for the registry. Three needs
follow: migrate the catalog; create a new tenant schema at the current head; and roll a
newly added migration across every existing tenant schema. The data plane must never
issue DDL, and the control plane must get the scripts without depending on data-plane
module *code*.

## Decision
Two mechanisms, one script timeline.

- **Script home.** A resources-only `tenant-schema-migrations` module holds the single
  ordered tenant timeline under `db/migration/tenant`. `tenant-admin-app` depends on it;
  no data-plane Java leaks into the control plane. One timeline (not per-module
  locations) avoids cross-module Flyway version collisions.
- **Catalog.** Spring-Boot Flyway in `tenant-admin-app`, scoped to schema `catalog`,
  migrates the registry at startup (`db/migration/catalog`).
- **Tenant schemas.** Migrated programmatically by `FlywaySchemaMigrator` (plumbing,
  via the `SchemaMigrator` SPI port): per schema, `defaultSchema=<schema>`, so each
  schema owns its `flyway_schema_history`. Used at provisioning (new schema) and by the
  `migrate-tenants` fan-out runner (`@Profile("migrate")`, pre-deploy) for existing
  schemas. The fan-out applies only each schema's missing migrations, with
  continue-and-collect failure semantics and `lock_timeout`/`statement_timeout`.
- **Data plane.** `core-financial-app` Flyway is disabled entirely.

## Consequences
DDL authority is concentrated in the control plane. Fan-out is a pre-deploy step, not
lazy at startup/first-request. A newly provisioned tenant is born at head; existing ones
are caught up by the fan-out. Migrations must be backward-compatible across a deploy
window (expand/contract) since app and schema versions overlap during rollout.
