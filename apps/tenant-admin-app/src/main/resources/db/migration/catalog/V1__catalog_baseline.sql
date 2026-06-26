-- CATALOG schema: the control plane's own system of record. Migrated by Spring-Boot
-- Flyway at tenant-admin-app startup (scoped to schema 'catalog').

CREATE TABLE tenant (
    tenant_id   UUID PRIMARY KEY,
    name        TEXT NOT NULL,
    schema_name TEXT NOT NULL UNIQUE,            -- routing target (schema-per-tenant)
    issuer_uri  TEXT UNIQUE,                     -- Keycloak realm issuer (realm-per-tenant)
    state       TEXT NOT NULL,                   -- PROVISIONING | ACTIVE | SUSPENDED | CLOSED
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE provisioning_job (                  -- saga state; makes provisioning restartable
    job_id     UUID PRIMARY KEY,
    tenant_id  UUID NOT NULL REFERENCES tenant(tenant_id),
    step       TEXT NOT NULL,
    status     TEXT NOT NULL,                    -- RUNNING | COMPLETED | FAILED | COMPENSATED
    detail     JSONB,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE outbox (                            -- control-plane outbox for tenant.* events
    id           UUID PRIMARY KEY,
    event_id     UUID NOT NULL,
    topic        TEXT NOT NULL,
    payload_json JSONB NOT NULL,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    sent_at      TIMESTAMPTZ NULL
);
