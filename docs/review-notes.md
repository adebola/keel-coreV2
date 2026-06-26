# Skeleton review notes (2026-06-25)

Findings from a walkthrough of the Phase 1 skeleton. Two items are **done**; the rest
are open recommendations, roughly in priority order.

## Done
- **`SuspendTenant` idempotency key.** Added `idempotencyKey` as the first field to match
  the `CreateTenant` convention. Every state-changing command now carries one.
- **`search_path` reset (tenant isolation).** `SchemaRoutingDataSource` is now fail-closed on
  both pool edges: a null-context checkout resets the path to empty (`SET search_path TO ''`)
  instead of inheriting a prior tenant's schema, and the handed-out connection is proxied so
  `close()` clears the path before it returns to the pool. Replaces the old "hardening to add"
  Javadoc note.
- **Spotless gating.** `spotless:check` is bound to the `verify` phase and active across all
  modules; the tree was reformatted with `spotless:apply` (Google Java Format). See toolchain
  caveat below.

## Open recommendations

### High value / do before C2
1. **Outbox relay + `EventPublisher` implementation.** ADR-0001's transactional outbox has no
   relay (poll unsent -> publish to Redpanda -> mark sent) and no `EventPublisher` impl. Until
   this exists no module can emit events in-transaction, which blocks the orchestrator bodies.
2. **`AssetTypeHandler` fail-closed on unknown asset codes.** The `default` branch silently
   coerces unknown codes to `FIAT`/scale-2, which for an asset-agnostic ledger is a latent
   correctness bug (mis-scaled asset reads back wrong). Back it with a real asset registry and
   throw on unknown codes rather than guessing.
3. **Property-based tests for ledger invariants first.** When the posting engine lands at C2,
   write the invariant suite (balanced-per-asset, conservation, balance == projection of events,
   monotonic per-account sequence, append-only) BEFORE stabilising the engine, per CLAUDE.md.

### Build / toolchain
4. **Pin the build JDK to 21.** google-java-format reaches into `javac` internals; the project
   targets `<release>21</release>` but a developer/CI box defaulting to a newer JDK (e.g. 25)
   fails `spotless:check` with `NoSuchMethodError`. Add a Maven toolchains entry or document
   `JAVA_HOME` = JDK 21 so the gate is reproducible. (CI should `setup-java` with 21.)
5. **Add JaCoCo coverage reporting** to CI — correctness is verified but coverage trend is not.
6. **Error Prone + NullAway on money paths** — already flagged as the intended next static-analysis
   step in the root pom; add via compiler `annotationProcessorPaths` once verified on the toolchain.

### Lower priority
7. **`keel-observability` is config-only** (logback). Name oversells it; fine for now.
8. **`notification-worker` is a bare stub** — event-consumption mechanics not yet built.
9. **No documented migration rollback/SLA** for the expand-contract tenant-schema fan-out.