/**
 * Rails module - PUBLISHED API. Outbound adapters to external Nigerian systems (NIBSS NIP, NIBSS
 * BVN). Pure plumbing: no domain of its own. Failure isolation (timeouts, circuit breakers,
 * bulkheads) lives in the internal adapters.
 */
package io.factorialsystems.keel.rails;
