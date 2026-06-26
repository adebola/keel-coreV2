# ADR-0002: Money value type and asset abstraction

## Status
Accepted (Phase 0)

## Context
Money must never lose precision, and Keel is asset-agnostic (NGN, eNaira, cNGN,
foreign currencies, future tokenised assets). Floating point is unacceptable; a
single hard-coded currency is too narrow.

## Decision
`Money` is an immutable value of integer minor units (`BigInteger`) tagged with an
`Asset` (code, `AssetClass`, scale). No `double`/`float` anywhere in money paths.
Arithmetic requires matching assets; a cross-asset operation throws
`MismatchedAssetException`. Adding a new rail adds an `Asset`, not a schema change.

## Consequences
Exact arithmetic and a ledger schema that is genuinely asset-agnostic. Display
formatting (applying `scale`) happens only at edges. FX between assets is an explicit
operation, never implicit coercion.
