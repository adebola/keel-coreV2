package io.factorialsystems.keel.idempotency;

import java.util.Optional;

/**
 * Stores idempotency keys with the hash of the originating request and its outcome, in the same
 * transaction as the write it protects. ADR-0004.
 */
public interface IdempotencyStore {
  Optional<String> findOutcome(IdempotencyKey key, String requestHash);

  void record(IdempotencyKey key, String requestHash, String outcome);

  /**
   * Atomically reserve {@code key} with {@code proposedOutcome} if it is new, and return the
   * canonical outcome for the key — the existing one on a replay, or the just-reserved value on the
   * first call. Use this BEFORE a non-idempotent side effect (e.g. allocating a tenant id) so a
   * retry with the same key resolves to the same outcome instead of repeating the side effect.
   *
   * @throws IdempotencyConflictException if the key was already used for a different request
   */
  String reserve(IdempotencyKey key, String requestHash, String proposedOutcome);
}
