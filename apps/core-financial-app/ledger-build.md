# Keel — Ledger Core
## Functional & Non-Functional Requirements (Revised)

| Attribute | Detail |
| --- | --- |
| Component | Ledger Core (`ledger` module in `core-financial-app`) |
| Pillar | Pillar 2 — Ledger Core |
| Converged-doc mapping | Revises CBS-FRS v3.0 **Layer 2 — Ledger & Accounting** (FR-2.x namespace and table format retained; builds on that layer's structure) |
| Source of truth | `Keel_General_Ledger.docx` (product description, authoritative) |
| Aligned to | ADR-0001 (outbox), ADR-0002 (Money/Asset), ADR-0003 (schema-per-tenant), ADR-0004 (idempotency), ADR-0005 (UTC), ADR-0006 (API conventions), ADR-0011 (realm-per-tenant), ADR-0012 (MyBatis) |
| Methodology | MoSCoW (MUST / SHOULD / COULD / WON'T-for-now), phased against the roadmap |
| Status | Draft for SME + Senior Eng review |

---

## A. What this revision changes, and why

CBS-FRS v3.0 gave us a thorough, well-structured Layer 2, written in the familiar idiom of a traditional core-banking ledger: a balance-table-as-truth model, a five-class chart of accounts with FX revaluation and accruals included, multi-currency accounts, and a fixed asset enum. That was a sensible starting point, drafted before the General Ledger product specification became the anchor for the ledger. As we align Layer 2 to that specification, several foundational choices shift — and because the shifts are architectural rather than cosmetic, this revision re-derives the ledger FRs directly from the GL spec so that the requirements and the product description stay coherent. The FR-2.x numbering and the table format are kept deliberately, so the two versions sit side by side for review and nothing is lost in the comparison.

The design direction rests on one principle applied three times: **push each invariant into the substrate — the data model and the type system — so that violations are impossible by construction, not merely prohibited by application discipline.** For the definitive record of customer money, the acceptance bar is "cannot happen," not "should not happen if the code is correct."

### A.1 Event-sourced, not state-oriented

The append-only event log is the system of record; every balance is a **fold** over it. A materialised balance row exists as a durable cache for O(1) reads, updated in the same transaction as each posting, but it is a *projection*, never an independent truth.

- **Correctness becomes falsifiable.** Because `balance == fold(events)`, a daily rebuild from genesis can *prove* the materialised balances correct. A state-oriented ledger has one representation of a balance and nothing to check it against but itself — you can fail to find it wrong, but you cannot prove it right. This is also what makes property-based testing of the invariants possible at all.
- **The default failure mode flips from silent to loud.** In a balance-as-truth ledger, a projection that drifts from history is invisible until someone reconciles. Here, drift between the fold and the cache is a detectable Sev-1.
- **Point-in-time, reversal-only correction, and downstream fan-out fall out for free** — and reconciliation, the platform's headline differentiator, consumes the ledger's own truth rather than a separate change-capture mechanism that can itself diverge.

One tension this revision resolves: v3.0 asked for projections to be reconciled against the event stream, while its data model did not yet include an event store, outbox, or idempotency table — an understandable gap when the event-sourced substrate isn't yet in place. This revision supplies that substrate, so the guarantee and the mechanism that delivers it now line up.

### A.2 Asset-as-data, not a hard-coded enum

An asset is a **value** — `Asset(code, assetClass, scale)` — not a type. Adding a rail (eNaira P2, cNGN P3, USD-pegged optionality P4) is a data change plus an adapter, never an `ALTER TABLE` across every tenant schema. The v3.0 enum `CBDC_CNGN / CBDC_ENAIRA / CRYPTO_BTC …` folds an asset and its regulatory class into a single token, and lists cNGN under CBDC where it is in fact a SEC-regulated stablecoin. Making `assetClass` a field — with cNGN as a `STABLECOIN` — turns that re-classification into a data correction rather than a migration. `scale` on the Asset is the single source of truth for minor-unit precision, so a 6- or 18-decimal asset coexists with 2-decimal Naira without ambiguity.

### A.3 Single-asset accounts, not multi-currency accounts

An account is fixed to exactly one asset at open. `balance(account)` is then a total function — one number, unambiguous — and "no cross-asset posting" is true by construction because there is nowhere for the wrong asset to land. A customer holding NGN and cNGN has two accounts; "show them together" is a consolidated **view** built once at the read layer, above the ledger. A multi-currency account optimises a different layer than the one that matters here: it buys a display convenience at the cost of an implicit currency parameter on every balance read, overdraft check, and hold.

---

## B. Scope

**In scope (this section):** accounts and the chart of accounts, journals and postings, the double-entry rules, the event store and its propagation, balances and holds, idempotency and concurrency, replay/point-in-time/reconciliation, the multi-asset model, the ledger read/write API, and per-tenant isolation.

**Deliberately out of scope — relocated to the product / reporting layer above the ledger:** functional-currency equivalents, FX revaluation, interest/fee **accruals**, IFRS 9 ECL provisioning, and balance-sheet / income-statement generation. The ledger's obligation is to store enough (asset, integer amount, UTC timestamps, classification, correlation) for that layer to compute these; it does not compute them itself (see FR-2.11.4).

**Requirements revised, moved, or superseded in this version:**

| v3.0 item | Reason |
| --- | --- |
| Multi-currency-per-account (FR-2.2.4 / FR-2.4.1) | Re-admits currency ambiguity into the write path; replaced by single-asset accounts + consolidated views |
| Hard-coded asset enum incl. `CBDC_CNGN` (FR-2.4.2) | Wrong classification; fights roadmap additivity; replaced by asset registry |
| 90-day replay cap (inherited from FR-1.3.2) | Conflicts with anytime point-in-time reconstruction and 10-year retention; replay is bounded by snapshots, not a hard window |
| Per-tenant monotonic JEID as the ordering primitive (FR-2.1.3) | A global counter is a contention point and gives no per-account gap detection; replaced by UUID `journal_id` + per-account sequence |
| 5,000 JE/s and 99.99% as MUST gates | Tier-1-bank targets; re-baselined to realistic pilot NFRs that are architected to scale |
| Accruals / ECL / FX revaluation as ledger FRs (FR-2.5, FR-2.4.3/2.4.4) | Product/reporting-layer scope; relocated |

---

## C. Functional Requirements

### FR-2.1 Accounts & Chart of Accounts

| FR-ID | Functional Requirement | Priority | Acceptance Criteria / Notes |
| --- | --- | --- | --- |
| FR-2.1.1 | System MUST open a ledger account fixed to exactly one asset and one normal balance side (DEBIT or CREDIT), with a classification label and an optional overdraft floor (default 0) | MUST | Account opens with asset, normal side, classification; a second asset cannot be added to an existing account |
| FR-2.1.2 | System MUST enforce single-asset accounts: any posting whose asset differs from the account's fixed asset is rejected with `mismatched_asset` | MUST | 1,000 wrong-asset postings: 100% rejected with `mismatched_asset` |
| FR-2.1.3 | System MUST support account lifecycle OPEN → FROZEN → CLOSED, with FROZEN reversible to OPEN; state transitions are recorded as events | MUST | A frozen account rejects new postings except authorised reversals (`account_frozen`); transitions emit `ledger.account.frozen/unfrozen.v1` |
| FR-2.1.4 | System MUST reject closure of any account whose posted balance is non-zero, with `non_zero_balance_on_close`; a closed account rejects all postings with `account_closed` | MUST | Close attempt at non-zero balance rejected; closed account rejects postings in 100% of tests |
| FR-2.1.5 | System MUST treat `classification` as a tenant-defined label used for reporting and CoA membership, without hard-coding product semantics into ledger logic | MUST | Arbitrary classification accepted; no ledger branch keys off classification value |
| FR-2.1.6 | System SHOULD ship an opinionated default chart-of-accounts template (deposit, clearing, suspense, fees, interest, loan control) that tenants extend, authored with the Banking SME | SHOULD | Template CoA provisioned per tenant; tenant can add accounts; **open question — see H.1** |
| FR-2.1.7 | System SHOULD support a hierarchical CoA with aggregate balance roll-up at each level, and expose account type mapping (Asset / Liability / Equity / Revenue / Income / Expense) for reporting | SHOULD | Roll-up returns aggregated posted balance at each level *(adopted from FRS v3.0 FR-2.2.1/2.2.2 — a legitimate reporting strength)* |
| FR-2.1.8 | System MUST assign each account an opaque UUID identifier, with a separate human-meaningful display number available for statements and CBN returns | MUST | Opaque `account_id` never overloaded with meaning; display number resolvable *(GL Open Q10 lean)* |

### FR-2.2 Double-Entry Journals & Postings

| FR-ID | Functional Requirement | Priority | Acceptance Criteria / Notes |
| --- | --- | --- | --- |
| FR-2.2.1 | System MUST accept only balanced journals: for every asset in the journal, total debits equal total credits. An unbalanced journal is rejected with `journal_unbalanced` — never stored-and-flagged | MUST | 1,000 imbalanced injections: 100% rejected with `journal_unbalanced`; no partial persistence |
| FR-2.2.2 | System MUST support multi-leg journals (≥ 2 postings), applied atomically — partial completion is impossible | MUST | 10-leg journal commits all-or-nothing; node killed mid-write rolls back cleanly |
| FR-2.2.3 | System MUST store each posting as a direction (DEBIT/CREDIT) and a non-negative integer minor-unit amount; signed amounts MUST NOT be stored. Amount < 0 is rejected with `negative_amount` | MUST | Posting persists `direction` + `amount_minor ≥ 0`; negative amount rejected |
| FR-2.2.4 | System MUST compute a posting's balance effect from its direction and the account's normal side: increase when they match, decrease otherwise | MUST | CREDIT-normal deposit increased by a credit, decreased by a debit; verified across both normal sides |
| FR-2.2.5 | System MUST reject any single journal that attempts to balance across different assets, with `cross_asset_journal` | MUST | NGN-vs-cNGN single journal rejected with `cross_asset_journal` |
| FR-2.2.6 | System MUST model a cross-asset (FX / conversion) movement as two balanced single-asset journals linked through a clearing/position account by a shared `correlation_id`, with rate and spread carried on the linking record — never as one cross-asset journal | MUST | Conversion produces two balanced single-asset journals sharing a `correlation_id`; rate stored on link *(GL Open Q2 lean)* |
| FR-2.2.7 | System MUST record for every journal: `journal_id` (UUID), `correlation_id`, optional `reverses` link, description, and posting datetime in UTC | MUST | All fields present and queryable |

### FR-2.3 Event Store & Event Sourcing

| FR-ID | Functional Requirement | Priority | Acceptance Criteria / Notes |
| --- | --- | --- | --- |
| FR-2.3.1 | System MUST persist an append-only event store per tenant as the system of record; writes are inserts only — no posted event is ever updated or deleted | MUST | Any UPDATE/DELETE on a posted event is impossible by schema/permission; verified in penetration test |
| FR-2.3.2 | System MUST wrap every event in the common envelope: `eventId`, `tenantId`, `type`, `version`, `occurredAt` (UTC), `correlationId`, `causationId`, `sequence` | MUST | 100% of events carry a complete envelope; `eventId` globally unique |
| FR-2.3.3 | System MUST emit a durable domain event for every state change, drawn from a small stable taxonomy: `ledger.account.opened/frozen/unfrozen/closed.v1`, `ledger.journal.posted.v1`, `ledger.journal.reversed.v1`, `ledger.hold.placed/released/captured.v1` | MUST | Each state change appends exactly one taxonomy event; `.v1` suffix present |
| FR-2.3.4 | System MUST fsync the event, its balance projection, and its outbox row in a single committed transaction before acknowledging the write to the caller | MUST | Kill process post-ack: event survives. Kill pre-ack: idempotent retry re-runs cleanly (see FR-2.8) |
| FR-2.3.5 | System SHOULD carry a per-entry integrity hash (SHA-256 over canonical envelope + postings) to make tampering evident in addition to append-only storage | SHOULD | Hash present and independently recomputable per entry *(adopted from FRS v3.0 FR-2.1.6)* |
| FR-2.3.6 | System SHOULD version event payloads independently (`.v1`) and support upcasting a prior version to the current shape so that replay survives schema evolution | SHOULD | A `.v1` payload replays under `.v2` logic via an upcaster; no replay break *(GL Open Q6)* |

### FR-2.4 Transactional Outbox & Domain Event Propagation

| FR-ID | Functional Requirement | Priority | Acceptance Criteria / Notes |
| --- | --- | --- | --- |
| FR-2.4.1 | System MUST use the transactional outbox pattern (ADR-0001): the same transaction that appends an event inserts an outbox row — never a dual write to Postgres and Redpanda | MUST | No code path publishes to the bus outside the committing transaction; verified by ArchUnit + review |
| FR-2.4.2 | System MUST relay committed outbox rows to Redpanda with at-least-once delivery; consumers deduplicate on `eventId` | MUST | Crash between commit and publish: event still delivered; duplicate delivery causes zero duplicate state |
| FR-2.4.3 | System MUST expose every domain event to the owning tenant via webhook, at-least-once, with `eventId` as the dedupe key — mirroring the internal bus contract | MUST | Tenant receives `journal.posted`, `hold.captured`, `journal.reversed` as they occur; duplicates deduplicated |
| FR-2.4.4 | System MUST maintain a partial index on unsent outbox rows (`sent_at IS NULL`) so relay poll cost stays bounded as the table grows | MUST | Relay poll plan uses the partial index at production volume |

### FR-2.5 Balances & Projections

| FR-ID | Functional Requirement | Priority | Acceptance Criteria / Notes |
| --- | --- | --- | --- |
| FR-2.5.1 | System MUST maintain a materialised balance row per (account, asset) holding `posted_minor`, `hold_minor`, and a `version`, updated **in the same transaction** as each posting (synchronous projection) | MUST | Balance row reflects a posting the instant the transaction is visible; no lag window on reads |
| FR-2.5.2 | System MUST serve the current balance from the materialised row (not by re-folding history), returning posted, hold, and available balances per asset | MUST | Balance read is a single indexed lookup, O(1) in history length |
| FR-2.5.3 | System MUST compute available balance as `posted − holds + permitted_overdraft`, and enforce it on every debit; a debit breaching it is rejected with `insufficient_available_balance` | MUST | Debit beyond available (no overdraft) rejected; holds correctly reduce availability |
| FR-2.5.4 | System MUST store `balance_after` (and per-account `sequence`) on every posting leg, giving O(1) statements and an independent per-line witness of the materialised balance | MUST | Statement lines carry running balance; latest `balance_after` equals the materialised row |
| FR-2.5.5 | System MUST treat the materialised balance as a cache: it MUST be exactly reproducible by folding the account's postings, and MUST NOT be the source of any correctness guarantee | MUST | `TRUNCATE`-and-rebuild reproduces every balance identically (verified in reconciliation, FR-2.9) |
| FR-2.5.6 | System MUST support overdraft only as an explicit per-account permission with a defined floor; absence of the permission is the default and a missing check is never the cause of a negative balance. Overdraft on a non-permitted account is rejected with `overdraft_not_permitted` | MUST | "Account may go negative" is encoded on the account, not inferred at posting time *(adopted from FRS v3.0 FR-2.3.3, corrected)* |

### FR-2.6 Holds (place / release / capture)

| FR-ID | Functional Requirement | Priority | Acceptance Criteria / Notes |
| --- | --- | --- | --- |
| FR-2.6.1 | System MUST place a hold that reduces available balance without affecting posted balance, recorded as `ledger.hold.placed.v1` | MUST | Hold placed: available reduced, posted unchanged; event emitted |
| FR-2.6.2 | System MUST release a hold (e.g. authorisation expiry), restoring available balance, recorded as `ledger.hold.released.v1` | MUST | Release restores availability; `hold_already_released` on double-release |
| FR-2.6.3 | System MUST capture a hold into a posting (turning committed-but-unposted value into posted value), recorded as `ledger.hold.captured.v1`; capture of a released/absent hold is rejected (`hold_already_captured` / `hold_not_found`) | MUST | Capture posts the journal and clears the hold atomically; invalid capture rejected |
| FR-2.6.4 | System MUST model holds as first-class events (placed/released/captured) so reconciliation can reason about authorised-but-unsettled value | MUST | Hold lifecycle fully reconstructable from events |

### FR-2.7 Corrections & Reversals

| FR-ID | Functional Requirement | Priority | Acceptance Criteria / Notes |
| --- | --- | --- | --- |
| FR-2.7.1 | System MUST correct errors only by posting a compensating (reversing) journal — never by updating or deleting posted history | MUST | No mutate/delete path exists; correction always creates a new journal |
| FR-2.7.2 | System MUST link a reversal to the original by `causationId`/`reverses`, keeping the original permanently visible | MUST | Reversal references original; original remains queryable forever *(adopted from FRS v3.0 FR-2.1.5)* |
| FR-2.7.3 | System MUST reject reversal of a non-existent journal (`journal_not_found`) and a second reversal of an already-reversed journal (`already_reversed`) | MUST | Both cases rejected with the stated codes |
| FR-2.7.4 | System MUST require elevated scope for reversals and record the acting identity in the event envelope | MUST | Reversal without elevated scope rejected; actor identity present on the reversal event |

### FR-2.8 Idempotency & Concurrency Control

| FR-ID | Functional Requirement | Priority | Acceptance Criteria / Notes |
| --- | --- | --- | --- |
| FR-2.8.1 | System MUST require an `Idempotency-Key` on every state-changing command (ADR-0004), storing key + request hash + outcome in the same transaction as the posting | MUST | First call posts and stores; retry returns stored outcome without re-posting |
| FR-2.8.2 | System MUST return the stored outcome for a repeated key with an identical body, and reject a repeated key with a different body as `idempotency_conflict` | MUST | Duplicate key + same body: no double-post. Duplicate key + different body: `idempotency_conflict` |
| FR-2.8.3 | System MUST serialise concurrent postings on shared accounts by pessimistic row locking: `SELECT … FOR UPDATE` on the affected balance rows in deterministic account-id order (deadlock avoidance), then validate and write | MUST | Two racing overdrafts on one account: exactly one wins, the other cleanly rejected |
| FR-2.8.4 | System MUST guarantee per-account monotonic, gap-free `sequence` numbers, enabling strict ordering and gap detection | MUST | 100M-posting stress test: per-account sequences strictly increasing, no gaps |
| FR-2.8.5 | System SHOULD provide a hot-account mitigation path (sharded sub-accounts that aggregate, or an async aggregation read model for read-heavy GLs) without changing the default synchronous model | SHOULD | Design leaves room for sharding a hot clearing GL; not built at pilot *(GL 5.3 / Open Q3)* |

### FR-2.9 Replay, Point-in-Time & Reconciliation

| FR-ID | Functional Requirement | Priority | Acceptance Criteria / Notes |
| --- | --- | --- | --- |
| FR-2.9.1 | System MUST reconstruct any account balance as at any historical instant by folding its postings up to that instant (point-in-time query) | MUST | As-of balance matches manual fold from the event log in 100% of test cases |
| FR-2.9.2 | System MUST run a daily full rebuild that folds the event log and asserts equality with every materialised balance row; any non-zero variance is a Sev-1 by definition | MUST | Daily rebuild reports zero variance; injected drift raises Sev-1 within the run |
| FR-2.9.3 | System MUST run a continuous cheap tripwire asserting each account's latest posting `balance_after` equals its materialised row, alerting on drift | MUST | Drift detected within 60 s of occurrence *(adopted from FRS v3.0 FR-2.3.5, made independent of the fold)* |
| FR-2.9.4 | System MUST be able to rebuild all balances from the event log for disaster recovery (the log, not a snapshot, is the recovery source of truth) | MUST | Full rebuild from genesis reproduces the entire balance set |
| FR-2.9.5 | System COULD periodically snapshot balances to bound point-in-time replay cost on high-volume accounts, replaying only from the latest snapshot forward | COULD | Deferred until replay cost warrants it *(GL Open Q7 lean: defer)* |

### FR-2.10 Multi-Asset Model & Asset Registry

| FR-ID | Functional Requirement | Priority | Acceptance Criteria / Notes |
| --- | --- | --- | --- |
| FR-2.10.1 | System MUST represent every amount as an integer count of minor units carrying its Asset (ADR-0002); floating point MUST NOT be used anywhere in ledger arithmetic | MUST | No `double`/`float` in ledger money paths; verified by review + ArchUnit |
| FR-2.10.2 | System MUST throw on arithmetic across different assets (`MismatchedAssetException` at runtime); assets are never implicitly converted at the ledger layer | MUST | `NGN.plus(cNGN)` throws; no implicit conversion path exists |
| FR-2.10.3 | System MUST model an Asset as data — `code`, `assetClass ∈ {FIAT, CBDC, STABLECOIN, CRYPTO}`, and `scale` (minor-unit precision) — with no per-currency columns or per-asset schema | MUST | Adding an asset requires no `ALTER TABLE` on ledger tables; cNGN classified `STABLECOIN`, eNGN `CBDC` |
| FR-2.10.4 | System MUST use `scale` as the single source of truth for an asset's precision, so 2-, 6-, and 18-decimal assets coexist in the same tables unambiguously | MUST | 18-decimal asset posts and reads without truncation alongside NGN |
| FR-2.10.5 | System SHOULD support the Asset set as a governed reference table (not only code constants) so Compliance/SME can register assets under change control | SHOULD | New asset registered via governed process; **open question — see H.2** |

### FR-2.11 Ledger API Surface

| FR-ID | Functional Requirement | Priority | Acceptance Criteria / Notes |
| --- | --- | --- | --- |
| FR-2.11.1 | System MUST expose a clear command/query split — commands (few, sharp, idempotent) change state; queries never do | MUST | No query endpoint mutates state; verified by contract tests |
| FR-2.11.2 | System MUST expose commands: open/freeze/unfreeze/close account; post journal; reverse journal; place/release/capture hold — each write requiring an `Idempotency-Key` | MUST | Each command present, idempotent, and audited |
| FR-2.11.3 | System MUST expose queries: account metadata; current balance (per asset); point-in-time balance (`asOf`); paginated statement with `balance_after`; journal with reversal linkage | MUST | Each query present; statements use cursor pagination over the append-only log, never offset |
| FR-2.11.4 | System MUST expose the read surface the reporting/product layer needs (asset, integer amount, UTC timestamps, classification, correlation) so functional-currency equivalents, revaluation, accruals, ECL, and financial statements can be computed **above** the ledger — the ledger MUST NOT compute them | MUST | Reporting layer can derive a functional-currency trial balance from ledger reads alone; ledger performs no revaluation/accrual |
| FR-2.11.5 | System MUST return a single machine-readable error shape (stable `code`, message, field detail) per ADR-0006, using the canonical codes in §E so callers branch on `code`, not prose | MUST | Every invariant violation returns its stated code; codes stable across versions |

### FR-2.12 Multi-Tenant Isolation

| FR-ID | Functional Requirement | Priority | Acceptance Criteria / Notes |
| --- | --- | --- | --- |
| FR-2.12.1 | System MUST place all ledger tables (accounts, journal_entries, postings, balances, holds, event_store, outbox, idempotency_keys) once per tenant schema (ADR-0003); routing sets `search_path` per authenticated tenant context so queries are written tenant-blind | MUST | A missing tenant predicate cannot leak cross-tenant data — the database enforces the boundary |
| FR-2.12.2 | System MUST NOT perform cross-tenant queries in the ledger; any aggregate cross-tenant signal is built downstream on the event bus with explicit isolation | MUST | No ledger query spans schemas; verified by review |
| FR-2.12.3 | System MUST authenticate every request to a tenant before ledger logic runs, requiring a trustworthy `tenantId` and scope claim (ADR-0011); sensitive operations require elevated scope and are audited as events | MUST | Unauthenticated/insufficient-scope calls rejected; sensitive ops carry actor identity |

---

## D. Ledger Invariants (the laws)

These are enforced in code on every write and continuously asserted by the property-based test suite. If any can be violated, the ledger is broken.

| # | Invariant | Enforced by | Violation code |
| --- | --- | --- | --- |
| I-1 | Balanced journals — debits equal credits per asset, per journal | FR-2.2.1 | `journal_unbalanced` |
| I-2 | Conservation — a journal leaves the sum of affected balances unchanged, per asset | FR-2.2.1–2 | (structural; test-asserted) |
| I-3 | Balance equals projection — every materialised balance equals the fold of that account's postings | FR-2.5.5, FR-2.9.2 | (Sev-1 on drift) |
| I-4 | No unauthorised negative balance — available balance never below the account's permitted floor | FR-2.5.3, FR-2.5.6 | `insufficient_available_balance` |
| I-5 | Asset integrity — every posting is in the account's fixed asset; no cross-asset postings | FR-2.1.2, FR-2.2.5 | `mismatched_asset`, `cross_asset_journal` |
| I-6 | Append-only history — no posted event, journal, or posting is ever updated or deleted | FR-2.3.1, FR-2.7.1 | (schema/permission-enforced) |
| I-7 | Monotonic ordering — per-account sequence numbers are gap-free and strictly increasing | FR-2.8.4 | (test-asserted) |

---

## E. Canonical error codes

`journal_unbalanced` · `cross_asset_journal` · `mismatched_asset` · `negative_amount` · `insufficient_available_balance` · `overdraft_not_permitted` · `account_not_open` · `account_frozen` · `account_closed` · `non_zero_balance_on_close` · `invalid_posting_direction` · `idempotency_conflict` · `hold_not_found` · `hold_already_released` · `hold_already_captured` · `journal_not_found` · `already_reversed`

---

## F. Non-Functional Requirements

| NFR-ID | Category | Requirement | Target / Verification |
| --- | --- | --- | --- |
| NFR-2.1 | Correctness | First among equals. Every trade-off defaults to stronger consistency, stronger audit, more testing. The ledger must never be wrong | Property-based invariant suite + golden-master replay pass on every build |
| NFR-2.2 | Consistency | Strong consistency on writes — a posted journal and its balance effect are atomic and durable before the caller is acknowledged | ACID kill-test: node killed mid-write rolls back with no partial journal |
| NFR-2.3 | Durability | No acknowledged write is ever lost; event + projection + outbox are fsync-durable in Postgres before ack | Crash-after-ack test: event present on recovery |
| NFR-2.4 | Reconciliation variance | Materialised balances that disagree with the event projection: target exactly **0**, proven by daily full rebuild; any non-zero value is a Sev-1, not a trend | Daily rebuild reports 0; matches roadmap "0 material open items > 24h" |
| NFR-2.5 | Auditability | Every movement reconstructable end-to-end: who, what, when (UTC), why, resulting balance. The event log **is** the audit log | 100% of state changes attributable and timestamped in UTC in audit sample |
| NFR-2.6 | Latency | Single internal transfer posts in low tens of ms at the service boundary under normal load; current balance reads in single-digit ms | Load test at pilot volume; read/write P99 within stated bands |
| NFR-2.7 | Throughput (pilot) | Sustain a realistic pilot rate (lean: ≥ 200 postings/s sustained at P99 ≤ 50 ms) with the architecture not precluding higher throughput via hot-account mitigation. **5,000 JE/s is a GA aspiration, not a pilot gate** | Load test on target infra; number ratified with SME/Senior Eng |
| NFR-2.8 | Availability | 99.9%+ for core ledger reads and writes at GA; read paths degrade gracefully (stale-but-labelled) before write paths do | Measured at GA; 99.9% per roadmap success metric (not 99.99%) |
| NFR-2.9 | Isolation | One tenant must never see, contend with, or corrupt another's data, even under application-layer bugs — enforced at the database (schema-per-tenant) | Annual third-party penetration test: zero cross-tenant leakage |
| NFR-2.10 | Time discipline | All persisted/transmitted timestamps are UTC Instants (ADR-0005); conversion to Africa/Lagos only at display edges; JVM runs `-Duser.timezone=UTC` | No `LocalDateTime` in persisted paths; event ordering unambiguous |
| NFR-2.11 | Retention | Events kept hot for an operational window (lean: rolling 18–24 months) then moved to cheaper immutable storage; nothing destroyed while a legal/regulatory obligation applies (NDPA + NTAA inform the schedule, owned by Compliance) | Hot window + archival tier configured; longest applicable obligation satisfied *(GL Open Q8)* |
| NFR-2.12 | Recovery | Correctness is restored from the event log, not from a possibly-stale balance snapshot | DR drill rebuilds balances from the log and matches pre-incident state |
| NFR-2.13 | Data protection | Ledger stores account IDs and amounts rather than rich PII; per-tenant export/deletion is clean (schema-per-tenant); PII scrubbing occurs at the OTel Collector, not in the application | NDPA export/delete exercised per tenant; telemetry scrubbed at collector |

---

## G. Traceability to CBS-FRS v3.0 Layer 2

This maps every v3.0 Layer 2 requirement to where it now sits, so the review can see that the earlier work is carried through rather than set aside — most requirements are carried forward or refined, a few are moved to the layer above the ledger, and a small number are superseded where the GL model takes a different direction.

| v3.0 item | Disposition | Where it lands |
| --- | --- | --- |
| FR-2.1.1 balanced-only | Carried forward | FR-2.2.1 |
| FR-2.1.5 reversal-as-paired-entry | Carried forward | FR-2.7.2 |
| FR-2.1.6 entry hash | Carried forward (as SHOULD) | FR-2.3.5 |
| FR-2.2.1 hierarchical CoA | Carried forward (reporting) | FR-2.1.7 |
| FR-2.2.3 CBN CoA template | Carried forward | FR-2.1.6 |
| FR-2.2.4 single/multi-currency account | Superseded (single-asset model) | FR-2.1.1 / 2.1.2 |
| FR-2.3.3 overdraft-configured | Carried forward (refined) | FR-2.5.6 |
| FR-2.3.4 hold/earmark | Carried forward + extended (capture) | FR-2.6 |
| FR-2.3.5 projection reconciliation | Carried forward (strengthened) | FR-2.9.2 / 2.9.3 |
| FR-2.4.1 multi-currency balances per account | Superseded | Single-asset accounts + consolidated view |
| FR-2.4.2 asset enum | Superseded | Asset registry, FR-2.10.3 |
| FR-2.4.3 functional-currency equivalent | Moved to reporting layer | FR-2.11.4 |
| FR-2.4.4 FX revaluation | Moved to reporting layer | Reporting layer |
| FR-2.5 accruals / ECL | Moved to product/reporting layer | Product/reporting layer |
| (not yet in v3.0) event store, outbox, write-path idempotency, holds-as-events, event taxonomy, per-account sequence, `balance_after`, replay/rebuild | Added in this revision (from GL spec) | FR-2.3, 2.4, 2.6, 2.8, 2.9 |

---

## H. Open questions carried forward (need an owner before v1.0)

1. **Chart of accounts** — Keel-provided template that tenants extend vs. fully tenant-defined. *Owner: Banking SME. Lean: provided template.* (FR-2.1.6)
2. **Asset registry** — code constants vs. governed reference table Compliance/SME manage. *Owner: Eng Lead + SME.* (FR-2.10.5)
3. **Concurrency** — confirm pessimistic locking + shard-later over optimistic versioning. *Owner: Senior Eng. Lean: pessimistic + shard later.* (FR-2.8.3/2.8.5)
4. **Pilot throughput number** — ratify NFR-2.7's target against expected design-partner volume. *Owner: Eng Lead + SME.*
5. **Retention window** — confirm hot window and archival tier against NDPA vs. NTAA. *Owner: Compliance + Eng.* (NFR-2.11)

*End of Ledger Core FR/NFR section — for SME + Senior Eng markup ahead of ratifying against the converged document.*
