# CLAUDE.md - Working context for Keel

This file gives an AI coding assistant (Claude Code) the context it needs to work
in this repository safely and consistently. Read it before making changes.

---

## 1. What this is

**Keel** is an AI-native core **Banking-as-a-Service (BaaS)** platform for the
Nigerian fintech market. Product brand **Keel**; legal entity **Factorial Systems
Ltd**. Keel is *infrastructure for licensed fintechs* (microfinance banks, lending
fintechs, PSBs) - analogous to how AWS enables services without being the service.
Tenants hold the CBN/SEC licences; Keel provides the ledger, rails and compliance
layer. Keel is NOT a licensed financial institution and does NOT custody assets.

Stage: pre-funding. Team: a founding engineer (Eng Lead), an incoming Senior
Backend Engineer, and a Banking SME. This shapes decisions toward correctness,
low operational overhead, and minimal recurring cost.

## 2. Status and history

- **Phase 0 (done):** platform foundations - the shared-kernel modules, the
  transactional outbox, observability, CI, and the seven ADRs (0001-0007).
- **Phase 1 (now):** this reactor. The full module/deployable structure exists as
  a buildable skeleton. **Domain logic is intentionally stubbed** - service impls
  throw `UnsupportedOperationException`. The build proper starts at **task C2: the
  first ledger domain migration**, then the ledger posting engine, then the
  orchestrator bodies and rail adapters.
- Package root changed to **`io.factorialsystems.keel`** (was `systems.factorial.keel`).

## 3. Non-negotiable principles

The ledger must never be wrong. Every trade-off defaults to stronger consistency,
stronger audit, more testing. Specifically:

- **Event-sourced.** Every state change is an immutable event. Balances are
  projections of events, never primary state.
- **Immutable.** Posted history is append-only. Correct mistakes by posting a
  **reversing journal**, never by UPDATE or DELETE.
- **Double-entry.** Every journal balances: total debits == total credits, *per
  asset*. An unbalanced journal cannot be posted.
- **Asset-agnostic.** The schema knows nothing about specific currencies. An asset
  is data, not structure. Adding a rail adds an `Asset`, never a column.
- **Multi-tenant.** Schema-per-tenant isolation (ADR-0003). No single-tenant code
  paths; no cross-tenant queries.
- **API-first.** Every capability is callable and testable via API before any UI.

## 4. Architecture

Modular monolith (option B): bounded Maven modules with hard api/internal
boundaries, composed into a few deployables. See README.md for the tree and the
dependency DAG.

**Three deployables:**
- `core-financial-app` - DATA plane (ledger, account, transaction, customer,
  rails, compliance). Runs least-privilege: no DDL, no cross-tenant access.
- `tenant-admin-app` - CONTROL plane (tenant). Runs privileged (DDL + Keycloak
  admin) to provision tenants. Shares no transaction with the data plane.
- `notification-worker` - webhook delivery off the event stream.

The Python AI fraud service is a separate repo (not in this reactor) and talks
over REST/gRPC.

## 5. Boundary rules (MUST follow when editing)

1. **Never import another module's `internal` package.** Other modules may use
   only a module's root package plus its `command` and `event` sub-packages.
   ArchUnit (`architecture-tests`) enforces this and the DAG; a violation fails
   the build. Do not weaken these rules to make code compile - fix the design.
2. **Never read another module's tables.** Ask that module's API. Each module owns
   its tables (prefixes: `ledger_*`, `acct_*`, `txn_*`, `cust_*`, `tenant_*`).
3. **Respect the DAG.** `ledger`, `rails`, `compliance`, `tenant` depend only on
   platform. `account` -> `ledger`. `customer` -> `rails`, `compliance`.
   `transaction` -> `ledger`, `account`, `rails`, `compliance`. **The data plane
   must never depend on `tenant`** (control plane) - communicate via `tenant.*`
   events and validated tenant context.
4. **Module communication:** synchronous = the other module's published interface
   (injected); asynchronous = domain events. Nothing else.

## 6. Coding conventions (MUST follow)

- **Money:** always `io.factorialsystems.keel.money.Money` - integer minor units,
  asset-tagged. **Never use `double`/`float` for money.** Cross-asset arithmetic
  throws `MismatchedAssetException` by design; do not catch-and-ignore it.
- **Time:** UTC `Instant` everywhere persisted/transported (ADR-0005). Convert to
  `Africa/Lagos` only at display edges.
- **Idempotency:** every state-changing command carries an idempotency key
  (ADR-0004); the write path must be safe to retry without double-posting.
- **Outbox:** never write to the DB and publish to Redpanda separately. Append the
  event and the outbox row in the *same* transaction (ADR-0001); the relay
  publishes; consumers dedupe on `eventId`.
- **Ledger invariants:** balanced per asset, conservation, balance == projection of
  events, no unauthorised negative balance, asset integrity, append-only,
  monotonic per-account sequence. Write **property-based tests** for these before
  stabilising ledger code - it is the highest-value test asset in the repo.
- **Serialisation (ADR-0008):** JSON for external APIs and the event store; JSON +
  schema discipline on the bus; protobuf/gRPC only for the Java<->Python AI hop.

## 7. Tech stack

Java 21, Spring Boot 4.0 (Jackson 3 — `tools.jackson.*`, never `com.fasterxml.*`),
Maven (multi-module). PostgreSQL 16. **MyBatis** for all data access (ADR-0012).
Flyway (control-plane only). **Keycloak** OAuth2/OIDC, realm-per-tenant (ADR-0011). Redpanda
(Kafka-compatible). OpenTelemetry -> self-hosted Grafana LGTM (Tempo/Loki/
Prometheus/Grafana). Testcontainers 2.x + ArchUnit + jqwik (ledger invariants).
Interim auth: Keycloak (ADR-0007). IDE: IntelliJ IDEA.

## 8. Build and run

```
pre-commit install                                  # gitleaks on every commit
docker compose -f ops/docker-compose.yml up -d      # Postgres + Redpanda + LGTM stack
mvn -DskipITs verify                                # build + ArchUnit + unit tests
mvn -pl modules/ledger test                         # one module in isolation
```

Run the data plane in a container with full telemetry:
`docker compose -f ops/docker-compose.yml --profile app up`. Or locally:
`mvn -pl apps/core-financial-app spring-boot:run`. Grafana at :3000; PII is scrubbed
at the OTel Collector (the NDPA control point) before anything reaches a backend.
Format with `mvn spotless:apply`.

## 9. What NOT to do

- Do not custody, transfer, or initiate movement of any digital asset - Keel is an
  observer/reconciler/reporter only (VASP line under ISA 2025 / ARIP).
- Do not put floating-point money anywhere.
- Do not relax ArchUnit rules to make something compile.
- Do not let a module read another module's tables or `internal` classes.
- Do not mutate or delete posted ledger history - reverse instead.
- Do not give the data plane DDL or cross-tenant privileges.

## 9b. Data access, security & migration (this generation)

- **MyBatis is the data-access standard (ADR-0012).** Mappers live in each module's
  `internal` package, annotated `@Mapper`; type handlers in `keel-persistence`. Bare
  `JdbcTemplate` is allowed ONLY in plumbing (schema routing, outbox relay, migration
  runners) - never for domain reads/writes.
- **Auth is realm-per-tenant (ADR-0011).** Data plane validates tokens per-request via
  `RegistryAuthenticationManagerResolver` (registry-backed, suspension enforced at auth);
  `TenantContextFilter` pins tenant+schema from the verified issuer; `SchemaRoutingDataSource`
  routes `search_path`. Control plane is single-issuer (`keel-admin`). Reusable pieces in
  `keel-security`. realm = tenant = schema.
- **Migration is plumbing (ADR-0010).** Tenant DDL is one timeline in the resources-only
  `tenant-schema-migrations` module. Catalog migrated by Boot Flyway in tenant-admin
  (scoped to `catalog`). Tenant schemas migrated programmatically: `FlywaySchemaMigrator`
  at provisioning, and the `migrate-tenants` `@Profile("migrate")` fan-out (continue-and-
  collect, timeouts) for existing schemas. `core-financial-app` never does DDL.

## 10. Pointers

- ADRs: `docs/adr/` (0001-0012, full text in-repo).
- Ops, CI, secrets scaffold: `ops/`, `.github/`, `ops/secrets/` (sops + age).
- Strategic roadmap and the ledger spec live in the project's document store
  (Drive / data room), not in git.
