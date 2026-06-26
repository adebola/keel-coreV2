# ADR-0012: MyBatis as the standard for data access

## Status
Accepted (Phase 1)

## Context
The team knows Spring JDBC, MyBatis and Hibernate to varying degrees; one standard is
wanted across the codebase. The core is an event-sourced, append-only, immutable ledger
where balances are projections - not a CRUD/mutable-object-graph domain.

## Decision
**MyBatis** is the standard for all module/domain data access. JPA/Hibernate is rejected:
its value (dirty checking, managed graphs, lazy loading, cascades) targets mutable CRUD
and adds hidden behaviour exactly where correctness and auditability matter most, while
its multi-tenancy SPI is friction against our `search_path` routing. MyBatis keeps SQL
explicit and reviewable, covers simple inserts through gnarly reporting (CBN returns,
reconciliation) uniformly, and maps JSONB / `Asset` / `Money` cleanly via type handlers.

Convention: each module owns its mappers under its `internal` package, annotated
`@Mapper`; type handlers and conventions live in `keel-persistence`; mappers are tested
against Testcontainers Postgres.

**Plumbing exception:** the lowest-level infrastructure - the `search_path` routing
datasource, the outbox relay poller, the Flyway runners - may use bare `JdbcTemplate`.
That is plumbing, not domain data access, and forcing it through mappers is ceremony.

## Consequences
One uniform, learnable data-access style; the SQL against the system of record is always
visible and reviewable. The cost is hand-written SQL and mapper maintenance, accepted
deliberately for a ledger.
