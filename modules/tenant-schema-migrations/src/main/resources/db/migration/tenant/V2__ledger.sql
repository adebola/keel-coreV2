-- LEDGER CORE (task C2). One copy of these tables lives in every tenant schema
-- (ADR-0003); the data plane reaches them tenant-blind via search_path routing.
-- The event store is the system of record; journal/posting/balance are
-- projections written in the same transaction (ledger-build.md FR-2.3, FR-2.5).
--
-- Amounts are NUMERIC(38,0) integer minor units: Money carries BigInteger and an
-- 18-decimal asset overflows BIGINT (FR-2.10.4). Never floating point.

-- ---------------------------------------------------------------------------
-- Asset registry (FR-2.10.3/2.10.5): an asset is data, not structure. Adding a
-- rail inserts a row here; ledger tables never grow per-currency columns.
CREATE TABLE ledger_asset (
    code        TEXT PRIMARY KEY,
    asset_class TEXT NOT NULL CHECK (asset_class IN ('FIAT','CBDC','STABLECOIN','CRYPTO')),
    scale       INT  NOT NULL CHECK (scale >= 0),
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
INSERT INTO ledger_asset (code, asset_class, scale) VALUES
    ('NGN',  'FIAT',       2),
    ('eNGN', 'CBDC',       2),
    ('cNGN', 'STABLECOIN', 2)
ON CONFLICT (code) DO NOTHING;

-- ---------------------------------------------------------------------------
-- Accounts (FR-2.1): fixed to exactly one asset and one normal side at open.
-- classification is a tenant-defined label (FR-2.1.5); overdraft_floor_minor is
-- the magnitude below zero the account may reach (0 = no overdraft, FR-2.5.6).
CREATE TABLE ledger_account (
    account_id            UUID PRIMARY KEY,
    display_number        TEXT NOT NULL UNIQUE,
    classification        TEXT NOT NULL,
    asset_code            TEXT NOT NULL REFERENCES ledger_asset (code),
    normal_side           TEXT NOT NULL CHECK (normal_side IN ('DEBIT','CREDIT')),
    state                 TEXT NOT NULL DEFAULT 'OPEN' CHECK (state IN ('OPEN','FROZEN','CLOSED')),
    overdraft_floor_minor NUMERIC(38,0) NOT NULL DEFAULT 0 CHECK (overdraft_floor_minor >= 0),
    created_at            TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at            TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- ---------------------------------------------------------------------------
-- Event store (FR-2.3): append-only system of record for every ledger state
-- change. sequence is the per-TENANT store position (identity; gaps from rolled
-- back transactions are fine) - the gap-free ordering guarantee (FR-2.8.4) is
-- the per-account posting sequence below, not this column.
CREATE TABLE ledger_event (
    sequence       BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    event_id       UUID NOT NULL UNIQUE,
    type           TEXT NOT NULL,
    version        INT  NOT NULL,
    occurred_at    TIMESTAMPTZ NOT NULL,
    correlation_id UUID,
    causation_id   UUID,
    payload        JSONB NOT NULL,
    hash           TEXT NOT NULL,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_ledger_event_type        ON ledger_event (type);
CREATE INDEX idx_ledger_event_correlation ON ledger_event (correlation_id);

-- Append-only enforcement (I-6), belt and braces: this trigger blocks UPDATE and
-- DELETE for EVERY role - including superusers and the privileged migration
-- role - so posted history is immutable even where keel_app grants don't apply
-- (dev compose runs as superuser). Corrections happen by reversal (FR-2.7.1).
CREATE FUNCTION ledger_forbid_mutation() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'ledger history is append-only (%.%)', TG_TABLE_SCHEMA, TG_TABLE_NAME;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER ledger_event_append_only
    BEFORE UPDATE OR DELETE ON ledger_event
    FOR EACH ROW EXECUTE FUNCTION ledger_forbid_mutation();

-- ---------------------------------------------------------------------------
-- Journals (FR-2.2.7, FR-2.7): posted_event_id links to the journal's
-- ledger.journal.posted event so a reversal can carry it as causationId. The
-- partial unique index makes a second reversal of the same journal impossible
-- structurally - 'already_reversed' cannot race.
CREATE TABLE ledger_journal (
    journal_id      UUID PRIMARY KEY,
    correlation_id  UUID NOT NULL,
    reverses        UUID REFERENCES ledger_journal (journal_id),
    posted_event_id UUID,
    description     TEXT,
    posted_at       TIMESTAMPTZ NOT NULL,
    hash            TEXT NOT NULL
);
CREATE UNIQUE INDEX uq_ledger_journal_reverses ON ledger_journal (reverses) WHERE reverses IS NOT NULL;
CREATE INDEX idx_ledger_journal_correlation ON ledger_journal (correlation_id);

CREATE TRIGGER ledger_journal_append_only
    BEFORE UPDATE OR DELETE ON ledger_journal
    FOR EACH ROW EXECUTE FUNCTION ledger_forbid_mutation();

-- ---------------------------------------------------------------------------
-- Postings (FR-2.2.3, FR-2.5.4, FR-2.8.4): direction + unsigned amount, never a
-- signed amount. balance_after and the gap-free per-account sequence give O(1)
-- statements and an independent per-line witness of the materialised balance.
CREATE TABLE ledger_posting (
    posting_id    UUID PRIMARY KEY,
    journal_id    UUID NOT NULL REFERENCES ledger_journal (journal_id),
    account_id    UUID NOT NULL REFERENCES ledger_account (account_id),
    direction     TEXT NOT NULL CHECK (direction IN ('DEBIT','CREDIT')),
    amount_minor  NUMERIC(38,0) NOT NULL CHECK (amount_minor >= 0),
    asset_code    TEXT NOT NULL REFERENCES ledger_asset (code),
    balance_after NUMERIC(38,0) NOT NULL,
    sequence      BIGINT NOT NULL,
    posted_at     TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_ledger_posting_account_seq UNIQUE (account_id, sequence)
);
CREATE INDEX idx_ledger_posting_journal      ON ledger_posting (journal_id);
CREATE INDEX idx_ledger_posting_account_time ON ledger_posting (account_id, posted_at, sequence);

CREATE TRIGGER ledger_posting_append_only
    BEFORE UPDATE OR DELETE ON ledger_posting
    FOR EACH ROW EXECUTE FUNCTION ledger_forbid_mutation();

-- ---------------------------------------------------------------------------
-- Materialised balance (FR-2.5.1): a same-transaction projection, exactly
-- reproducible from postings (FR-2.5.5) - never a source of truth. last_sequence
-- doubles as the per-account gap-free sequence allocator, incremented under the
-- SELECT ... FOR UPDATE lock the posting engine takes on this row (FR-2.8.3/4).
CREATE TABLE ledger_balance (
    account_id    UUID PRIMARY KEY REFERENCES ledger_account (account_id),
    asset_code    TEXT NOT NULL REFERENCES ledger_asset (code),
    posted_minor  NUMERIC(38,0) NOT NULL DEFAULT 0,
    hold_minor    NUMERIC(38,0) NOT NULL DEFAULT 0 CHECK (hold_minor >= 0),
    last_sequence BIGINT NOT NULL DEFAULT 0,
    version       BIGINT NOT NULL DEFAULT 0,
    updated_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- ---------------------------------------------------------------------------
-- Holds (FR-2.6): PLACED -> RELEASED | CAPTURED, with the state shape checked
-- structurally so an inconsistent row (e.g. CAPTURED without a journal) is
-- impossible.
CREATE TABLE ledger_hold (
    hold_id            UUID PRIMARY KEY,
    account_id         UUID NOT NULL REFERENCES ledger_account (account_id),
    amount_minor       NUMERIC(38,0) NOT NULL CHECK (amount_minor > 0),
    asset_code         TEXT NOT NULL REFERENCES ledger_asset (code),
    state              TEXT NOT NULL DEFAULT 'PLACED' CHECK (state IN ('PLACED','RELEASED','CAPTURED')),
    reason             TEXT,
    correlation_id     UUID,
    placed_at          TIMESTAMPTZ NOT NULL,
    released_at        TIMESTAMPTZ,
    captured_at        TIMESTAMPTZ,
    capture_journal_id UUID REFERENCES ledger_journal (journal_id),
    CONSTRAINT ck_ledger_hold_state_shape CHECK (
        (state = 'PLACED'   AND released_at IS NULL     AND captured_at IS NULL     AND capture_journal_id IS NULL) OR
        (state = 'RELEASED' AND released_at IS NOT NULL AND captured_at IS NULL     AND capture_journal_id IS NULL) OR
        (state = 'CAPTURED' AND captured_at IS NOT NULL AND released_at IS NULL     AND capture_journal_id IS NOT NULL)
    )
);
CREATE INDEX idx_ledger_hold_account_placed ON ledger_hold (account_id) WHERE state = 'PLACED';

-- ---------------------------------------------------------------------------
-- Least-privilege grants for the data-plane role (keel_app): INSERT+SELECT only
-- on append-only history; UPDATE only on mutable projections/state. Also closes
-- the V1 gap (outbox / idempotency_keys had no grants). Guarded: dev compose
-- runs as a superuser and has no keel_app role - there the append-only trigger
-- still enforces I-6. Ops runbook: create keel_app BEFORE tenant provisioning
-- in shared environments.
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'keel_app') THEN
        EXECUTE format('GRANT USAGE ON SCHEMA %I TO keel_app', current_schema());
        GRANT SELECT, INSERT         ON ledger_event, ledger_journal, ledger_posting TO keel_app;
        GRANT SELECT, INSERT, UPDATE ON ledger_account, ledger_balance, ledger_hold  TO keel_app;
        GRANT SELECT, INSERT, UPDATE ON outbox, idempotency_keys                     TO keel_app;
        GRANT SELECT                 ON ledger_asset                                 TO keel_app;
        EXECUTE format('GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA %I TO keel_app', current_schema());
    END IF;
END $$;
