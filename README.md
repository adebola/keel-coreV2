# Keel

AI-native core Banking-as-a-Service platform for the Nigerian fintech market.
Product brand: **Keel**. Legal entity: **Factorial Systems Ltd**.

A single, clean **multi-module Maven monorepo** organised as a modular monolith:
bounded modules with hard api/internal boundaries, composed into a few deployables.
Splitting a module into its own service later is a packaging change, not a rewrite.

## Layout

```
platform/            shared kernel - leaf libraries every module may depend on
platform/keel-security      multi-realm resolver stack, schema routing (plumbing)
platform/keel-persistence   MyBatis type handlers + conventions
modules/             business capabilities (ledger account transaction customer
                       rails compliance tenant) - api/internal split, own tables
modules/tenant-schema-migrations  resources-only: the tenant-schema Flyway timeline
apps/                deployables (core-financial-app, tenant-admin-app, notification-worker)
architecture-tests/  ArchUnit DAG + boundary enforcement (load-bearing)
ops/                 docker-compose: Postgres, Redpanda, OTel Collector, Tempo,
                       Loki, Prometheus, Grafana; secrets/ (sops + age)
.github/             CI (verify / security / integration) + Dependabot
docs/adr/            architecture decision records 0001-0010
```

## Dependency DAG (enforced by ArchUnit)

```
ledger      -> platform
rails       -> platform
compliance  -> platform
tenant      -> platform            (control plane; data plane must NOT depend on it)
account     -> platform, ledger
customer    -> platform, rails, compliance
transaction -> platform, ledger, account, rails, compliance
```

## Quick start

```
pre-commit install                                   # gitleaks on every commit
docker compose -f ops/docker-compose.yml up -d       # Postgres + Redpanda + LGTM
mvn -DskipITs verify                                  # build + ArchUnit + unit tests
docker compose -f ops/docker-compose.yml --profile app up   # + run core-financial-app
```

Grafana: http://localhost:3000 (anonymous admin). PII is scrubbed at the OTel
Collector before telemetry reaches any backend - the NDPA control point.

> Generated without access to Maven Central; run `mvn verify` locally to confirm the
> build. Domain logic is intentionally stubbed - the real build starts at task C2
> (first ledger migration). See CLAUDE.md for full working context.
