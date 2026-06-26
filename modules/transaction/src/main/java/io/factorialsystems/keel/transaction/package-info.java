/**
 * Transaction module - PUBLISHED API. Orchestrates transfers, holds, reversals and idempotency over
 * the ledger. Today a single @Transactional unit; if extracted to its own deployable later, the
 * orchestrator becomes a saga with compensations.
 */
package io.factorialsystems.keel.transaction;
