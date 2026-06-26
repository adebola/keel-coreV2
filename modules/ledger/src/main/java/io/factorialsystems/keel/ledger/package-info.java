/**
 * Ledger module - PUBLISHED API.
 *
 * <p>The event-sourced, immutable, double-entry, asset-agnostic ledger; the single source of truth
 * for balances. The root package plus the {@code command} and {@code event} sub-packages are the
 * published surface. Everything under {@code internal} is module-private and that boundary is
 * enforced by ArchUnit.
 */
package io.factorialsystems.keel.ledger;
