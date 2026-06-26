-- TENANT-SCHEMA baseline. Applied into every tenant schema by the provisioner
-- (at creation) and by the migrate-tenants fan-out runner (for existing schemas).
-- Single ordered timeline; each tenant schema keeps its own flyway_schema_history.

CREATE TABLE IF NOT EXISTS outbox (
    id           UUID PRIMARY KEY,
    event_id     UUID NOT NULL,
    topic        TEXT NOT NULL,
    payload_json JSONB NOT NULL,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    sent_at      TIMESTAMPTZ NULL
);
CREATE INDEX IF NOT EXISTS idx_outbox_unsent ON outbox (created_at) WHERE sent_at IS NULL;

CREATE TABLE IF NOT EXISTS idempotency_keys (
    key          TEXT PRIMARY KEY,
    request_hash TEXT NOT NULL,
    outcome      TEXT NOT NULL,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- V2__ledger.sql (ledger_account, ledger_journal, ledger_posting ...) arrives at C2.
