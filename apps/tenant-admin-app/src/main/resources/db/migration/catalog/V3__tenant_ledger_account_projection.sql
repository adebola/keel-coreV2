-- CATALOG schema, V3: control-plane read projection of a tenant's ledger accounts.
--
-- The control plane must never read the data plane's ledger schemas (CLAUDE.md §5/§9), so
-- account counts are sourced from ledger.account.opened/closed events off Redpanda and folded
-- into this per-account projection. open_accounts is COUNT(*) WHERE NOT closed. The upsert on
-- (tenant_id, account_id) makes ingestion idempotent under at-least-once delivery; per-tenant
-- Kafka keying preserves open->close order. Eventually consistent by design.
--
-- Idempotent DDL (IF NOT EXISTS) so re-runs are safe.

CREATE TABLE IF NOT EXISTS tenant_ledger_account (
    tenant_id  UUID NOT NULL,
    account_id UUID NOT NULL,
    closed     BOOLEAN NOT NULL DEFAULT FALSE,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (tenant_id, account_id)
);

-- Serves the open-account count without scanning closed rows.
CREATE INDEX IF NOT EXISTS idx_tenant_ledger_account_open
    ON tenant_ledger_account (tenant_id) WHERE NOT closed;
