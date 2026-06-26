package io.factorialsystems.keel.idempotency;

import java.util.Optional;

/**
 * Stores idempotency keys with the hash of the originating request and its outcome, in the same
 * transaction as the write it protects. ADR-0004.
 */
public interface IdempotencyStore {
  Optional<String> findOutcome(IdempotencyKey key, String requestHash);

  void record(IdempotencyKey key, String requestHash, String outcome);
}
