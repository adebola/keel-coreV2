# Build Brief — `tenant-admin-app` (Keel Control Plane)

**For:** Claude Code, working in the existing Keel monorepo (`io.factorialsystems.keel`).
**Goal:** Implement the control-plane tenant lifecycle — provisioning, suspension/resume,
closure — replacing the current stubs with working code, grounded in FRS Layer 1 and the
project's recorded ADRs.

Treat this as an implementation spec, not a greenfield. The reactor, modules, security
config, Flyway migrator, fan-out runner and catalog baseline already exist; you are filling
in bodies, adding the API, the registry persistence, the Keycloak realm provisioner, and the
outbox relay, with tests.

---

## 1. Context

Keel is an AI-native core Banking-as-a-Service platform. `tenant-admin-app` is the **control
plane**: it provisions and governs tenants. It is physically separate from the data plane
(`core-financial-app`) because it holds privileges the data plane must never have — DDL on the
database and Keycloak realm-administration. It owns the **catalog** schema (the tenant
registry); it does **not** touch tenant business data.

**`realm = tenant = schema`** is one boundary enforced three ways: provisioning creates a
Keycloak realm, a Postgres schema, and a registry row that binds them.

---

## 2. Non-negotiable constraints

- **Package root:** `io.factorialsystems.keel`.
- **Control plane only.** `tenant-admin-app` and the `tenant` module MUST NOT depend on any
  data-plane module (`ledger`, `account`, `transaction`, `customer`, `rails`, `compliance`).
  ArchUnit enforces this — do not weaken it.
- **Data access:** **MyBatis** for all registry/domain access (mappers under the `tenant`
  module's `internal` package, annotated `@Mapper`; type handlers from `keel-persistence`).
  Bare `JdbcTemplate` is allowed **only** in plumbing — the outbox relay and the Flyway
  runners. (ADR-0012.)
- **Outbox, not dual-write:** domain state changes and their events are written in the **same
  DB transaction** (registry row + `outbox` row). A relay publishes asynchronously. (ADR-0001.)
- **UTC** for every persisted/transported timestamp (`Instant`, `timestamptz`). (ADR-0005.)
- **Idempotency** on every state-changing command via a client `Idempotency-Key`. (ADR-0004.)
- **JSON** for the API and the event payloads. (ADR-0008.)
- **Errors:** RFC 7807 `application/problem+json`. Cursor pagination, `/v1` versioning,
  `X-Request-Id` propagation. (ADR-0006.)
- **Migration ownership:** the data plane never issues DDL; tenant schemas are migrated by the
  provisioner and the fan-out runner only. (ADR-0010.)

---

## 3. What already exists (extend, do not recreate)

`apps/tenant-admin-app/.../`
- `TenantAdminApplication.java` — `@SpringBootApplication` + `@MapperScan(annotationClass=Mapper.class)`.
- `migration/FlywaySchemaMigrator.java` — implements `SchemaMigrator`; per-schema Flyway with
  own history + lock/statement timeouts. **Keep as-is.**
- `migration/MigrateTenantsRunner.java` — `@Profile("migrate")` fan-out, continue-and-collect.
  **Keep as-is.**
- `keycloak/StubRealmProvisioner.java` — **REPLACE** with a real implementation (§7).
- `config/AdminSecurityConfig.java` — single-issuer (`keel-admin`) resource server. **Extend**
  with method security + per-endpoint authorities (§8).
- `resources/application.yml` — Flyway scoped to `catalog`; single issuer. **Extend** (§9).
- `resources/db/migration/catalog/V1__catalog_baseline.sql` — `tenant`, `provisioning_job`,
  `outbox`. **Extend** with a `V2` (§6).

`modules/tenant/.../`
- api: `TenantAdminService`, `Tenant`, `TenantState` (PROVISIONING/ACTIVE/SUSPENDED/CLOSED).
- `command/CreateTenant`, `command/SuspendTenant`; `event/TenantCreated`, `event/TenantSuspended`.
- `spi/SchemaMigrator`, `spi/RealmProvisioner` (plumbing ports implemented in the app).
- `internal/TenantProvisioner` — **stub to implement** (§5).
- `internal/TenantAdminServiceImpl` — **stub to implement**.

Platform you will use: `keel-security` (`KeelJwtAuthoritiesConverter`), `keel-persistence`
(`JsonbTypeHandler`), `keel-events` (`DomainEvent`, `EventEnvelope`, `OutboxRecord`),
`keel-idempotency` (`IdempotencyKey`, `IdempotencyStore`), `keel-api-conventions`
(`PageResponse`, RFC 7807 helpers), `keel-observability`.

---

## 4. Functional scope (mapped to FRS Layer 1)

| Requirement | What to build |
|---|---|
| **FR-1.1.1** — provision a tenant via one API call: isolated namespace + default RBAC + unique tenant ID, **< 60 s** | `POST /v1/tenants` → provisioning saga (§5) |
| **FR-1.1.2 / NFR-1.6** — strict isolation | schema-per-tenant + realm-per-tenant binding written to the registry; never allow cross-tenant references |
| **FR-1.1.4** — suspension (read-only) + closure with 30-day retention | `suspend` / `resume` / `close` lifecycle + state machine (§5); emit `tenant.suspended`. (The data plane maps SUSPENDED → HTTP 423; that is its concern, not yours.) |
| **FR-1.1.3** — tenant-level config overrides without deploy | `tenant_config` table + `GET/PUT /v1/tenants/{id}/config` (SHOULD; include if time allows) |
| **FR-1.2.2** — MFA for privileged ops | require an MFA'd token for create/suspend/close (check `amr`/`acr` claim; reject otherwise) |
| **FR-1.2.3** — default RBAC roles (Tenant Admin, Operator, Read-Only, Compliance) | created in the new tenant realm from the realm template (§7) |
| **FR-1.2.6** — log every authZ event (user, tenant, IP, ts, action, outcome) | `audit_log` table + write an entry for every privileged operation (§6, §8) |
| **FR-1.3.1 / 1.3.3 / 1.3.5** — durable, ordered, at-least-once, idempotent, tenant-scoped events | outbox relay → Redpanda topic `keel.control.tenant` (§7) |
| **FR-1.5.1 / 1.5.2 / 1.5.3 / 1.5.5** — health, JSON logs (tenant/trace/span), Prometheus, OTel | Actuator + Micrometer + OTel spans on saga steps (§10) |

**Explicitly out of scope here:** data-plane runtime, end-customer auth, tenant business
tables, white-label (FR-1.1.6), SAML/LDAP (FR-1.2.5), fine-grained ABAC (FR-1.2.4), tenant
cloning (FR-1.1.5), maker-checker dual-auth (note as a future control), and the tier-1 NFRs
(99.99% / active-active / RTO-RPO infra) — design for **restartability**, do not build HA infra.

---

## 5. The provisioning saga (core of this work)

Implement `TenantProvisioner.provision(...)` as a **restartable, compensating saga**, tracking
each step in `provisioning_job`. Steps:

```
1. REGISTRY_WRITE   allocate tenantId (UUID) + schemaName ("tenant_" + short id);
                    insert tenant row state=PROVISIONING  (MyBatis, in a tx)
2. SCHEMA_MIGRATE   schemaMigrator.migrate(schemaName)     (creates schema + runs db/migration/tenant)
3. REALM_CREATE     issuerUri = realmProvisioner.createRealm(tenantId)   (Keycloak realm from template)
4. ACTIVATE         update tenant set issuer_uri, state=ACTIVE;
                    insert outbox row (tenant.created)     (registry + outbox in ONE tx)
5. (relay publishes tenant.created asynchronously)
```

Rules:
- **Idempotent & restartable:** each step records status in `provisioning_job`
  (RUNNING/COMPLETED/FAILED/COMPENSATED). Re-invoking provisioning for the same job resumes
  from the first non-COMPLETED step. The `SchemaMigrator` and `RealmProvisioner` must be
  idempotent (schema migrate is naturally idempotent; realm create must reconcile if the realm
  already exists).
- **Compensation on failure:** if a later step fails, compensate completed side-effects in
  reverse — delete the realm (if created), drop the schema (if created and empty of business
  data), mark `tenant.state = CLOSED`/failed, record the error. Surface a clear failure.
- **Within 60 s** (FR-1.1.1): keep steps tight; the slow step is realm creation — measure it.

**State machine** (reject invalid transitions with HTTP 409):

```
(none) → PROVISIONING → ACTIVE
ACTIVE ⇄ SUSPENDED            (suspend / resume)
ACTIVE | SUSPENDED → CLOSED   (close; 30-day retention before deprovision)
```

`suspend` / `resume` / `close` each: validate transition → update registry state (tx) →
insert outbox event (`tenant.suspended` / `tenant.resumed` / `tenant.closed`) in the same tx →
write audit log. Suspension is immediate at the data plane because its resolver re-checks the
registry every request (already built in `keel-security`).

---

## 6. Data model — extend the catalog schema

Add `V2__catalog_audit_idempotency.sql` under `db/migration/catalog`:

- `audit_log(id UUID pk, actor TEXT, tenant_id UUID, action TEXT, outcome TEXT, ip TEXT,
  detail JSONB, created_at timestamptz default now())` — FR-1.2.6.
- `idempotency_keys(key TEXT pk, request_hash TEXT, outcome TEXT, created_at timestamptz)` —
  control-plane idempotency (ADR-0004).
- *(optional, FR-1.1.3)* `tenant_config(tenant_id UUID, key TEXT, value JSONB, updated_at
  timestamptz, primary key(tenant_id,key))`.

`tenant` already has `issuer_uri` and `schema_name UNIQUE`. Keep all catalog DDL idempotent
(`IF NOT EXISTS`). Catalog migrations run at app startup (Spring-Boot Flyway, scoped to
`catalog`) — do not change that wiring.

MyBatis mappers (in `modules/tenant/.../internal/persistence`, `@Mapper`):
`TenantMapper` (insert, findById, list w/ cursor, updateState, setIssuer),
`ProvisioningJobMapper` (insert, updateStatus, findByTenant),
`OutboxMapper` (insert),
`AuditLogMapper` (insert).
Use `keel-persistence` type handlers for JSONB; UUID/Instant map natively. Set the datasource
default schema to `catalog` (e.g. JDBC `?currentSchema=catalog`) so mappers use unqualified
table names.

---

## 7. Plumbing to implement

**`KeycloakRealmProvisioner implements RealmProvisioner`** (replaces `StubRealmProvisioner`):
- Add dependency `org.keycloak:keycloak-admin-client` (align with Keycloak 26.x).
- Create a versioned resource `resources/keycloak/tenant-realm-template.json` — a
  `RealmRepresentation` carrying: realm roles `tenant-admin`, `tenant-developer`,
  `tenant-operator`, `tenant-viewer`; an API client (`tenant-api`, confidential, service
  accounts on, PKCE S256 for any interactive client); and capability client scopes
  (`ledger:read`, `account:open`, `transfer:execute`, `customer:register`, `compliance:screen`
  — emitted into the `scope` claim). Record the template **version**.
- `createRealm(tenantId)`: realm name `tenant-<id>`; create from template; set branding; seed
  the first `tenant-admin` user (or leave to a follow-up call); return issuer URI
  `${KEYCLOAK_BASE}/realms/tenant-<id>`. **Idempotent** — if the realm exists, reconcile.
- Master-realm admin credentials (the `keel-provisioner` identity) come from config; never log
  them. Realm creation is a master-realm privilege — this is why it lives only here.

**`TenantOutboxRelay`** (plumbing — `JdbcTemplate` + spring-kafka): `@Scheduled` poll of
`catalog.outbox WHERE sent_at IS NULL ORDER BY created_at`, publish each to Redpanda topic
`keel.control.tenant` (key = tenantId for ordering), mark `sent_at`. At-least-once; downstream
consumers dedupe on `eventId` (FR-1.3.3). Add `spring-kafka` + Redpanda bootstrap config.

---

## 8. API surface

Build `TenantController` (`/v1/tenants`), JSON, RFC 7807 errors, `@EnableMethodSecurity`:

| Method & path | Action | Auth (role AND scope) | Notes |
|---|---|---|---|
| `POST /v1/tenants` | provision | `tenant-provisioning-operator` + `SCOPE_tenant:provision` | `Idempotency-Key` header required; **MFA token required**; 202 Accepted + job id, or 201 with tenant |
| `GET /v1/tenants/{id}` | read | `support-readonly` + `SCOPE_tenant:read` | 200 / 404 |
| `GET /v1/tenants` | list | `support-readonly` + `SCOPE_tenant:read` | cursor pagination (`PageResponse`) |
| `POST /v1/tenants/{id}/suspend` | suspend | `tenant-provisioning-operator` + `SCOPE_tenant:suspend` | MFA; 409 on bad transition |
| `POST /v1/tenants/{id}/resume` | resume | `tenant-provisioning-operator` + `SCOPE_tenant:suspend` | MFA |
| `POST /v1/tenants/{id}/close` | close | `platform-super-admin` + `SCOPE_tenant:suspend` | MFA; starts 30-day retention |

`platform-super-admin` is composite (inherits the others), so it satisfies all of the above.
Authorities come from the verified `keel-admin` token via `KeelJwtAuthoritiesConverter`
(`ROLE_*` from realm roles, `SCOPE_*` from scopes). **MFA enforcement:** for privileged
endpoints, reject (403) unless the token shows MFA (`amr` contains `mfa`/`otp`, or `acr` meets
your threshold). Every privileged call writes an `audit_log` row (actor=JWT `sub`, tenant,
action, outcome, IP, `X-Request-Id`).

---

## 9. Configuration (`application.yml` additions)

- Datasource: privileged role, `?currentSchema=catalog`; secrets via env (sops).
- Keycloak admin: base URL, master realm, `keel-provisioner` client id/secret (env).
- Kafka/Redpanda: bootstrap servers, producer config; topic `keel.control.tenant`.
- Actuator: expose `health`, `info`, `prometheus`; liveness/readiness groups.
- Keep: Flyway `enabled: true`, `schemas: [catalog]`, `locations: classpath:db/migration/catalog`;
  single-issuer resource server (`keel-admin`).

Add dependencies: `keycloak-admin-client`, `spring-kafka`, `spring-boot-starter-actuator`,
`micrometer-registry-prometheus`, `spring-boot-starter-validation`.

---

## 10. Observability (FR-1.5)

- Actuator liveness/readiness for the orchestrator (FR-1.5.1).
- Structured JSON logs via `keel-observability`, every line carrying `service`, `version`,
  `tenant_id`, `trace_id`, `span_id` (FR-1.5.2).
- Micrometer → Prometheus, ≤15 s scrape (FR-1.5.3).
- OTel spans wrapping each saga step (`provision.registry`, `provision.schema`,
  `provision.realm`, `provision.activate`) and a `provisioning.duration` timer to prove the
  <60 s budget (FR-1.5.5 / FR-1.1.1).

---

## 11. Testing (required)

- **Testcontainers Postgres:** run catalog migrations; provision a tenant schema end-to-end;
  assert `tenant` row, `provisioning_job` steps COMPLETED, `flyway_schema_history` exists in
  the new schema, `outbox` row written.
- **Saga unit tests:** happy path; failure injected at each step → correct compensation and
  state; re-invoke after partial failure → resumes idempotently.
- **Idempotency test:** same `Idempotency-Key` twice → one tenant, second returns the stored
  outcome.
- **Realm provisioner:** Testcontainers Keycloak if feasible, else a contract test with a mock;
  assert idempotent re-create reconciles.
- **API integration test:** `POST /v1/tenants` → 201/202, tenant ACTIVE within 60 s; authZ
  rejections (missing role/scope → 403; missing MFA → 403); bad transition → 409.
- **ArchUnit:** confirm `tenant-admin-app` / `tenant` do not depend on data-plane modules.
