-- CATALOG schema, V2: audit trail (FR-1.2.6) and control-plane idempotency (ADR-0004).
-- Idempotent DDL (IF NOT EXISTS) so re-runs are safe.

CREATE TABLE IF NOT EXISTS audit_log (
    id         UUID PRIMARY KEY,
    actor      TEXT NOT NULL,                   -- JWT sub of the operator
    tenant_id  UUID,                            -- target tenant (null for non-tenant ops)
    action     TEXT NOT NULL,                   -- e.g. tenant.create, tenant.suspend
    outcome    TEXT NOT NULL,                   -- SUCCESS | DENIED | FAILED
    ip         TEXT,                            -- caller IP
    detail     JSONB,                           -- request id, reason, error, etc.
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_audit_log_tenant ON audit_log (tenant_id, created_at);

CREATE TABLE IF NOT EXISTS idempotency_keys (
    key          TEXT PRIMARY KEY,
    request_hash TEXT NOT NULL,
    outcome      TEXT NOT NULL,                 -- stored result returned on replay
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now()
);
