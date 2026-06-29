package io.factorialsystems.keel.tenant.internal;

import io.factorialsystems.keel.idempotency.IdempotencyConflictException;
import io.factorialsystems.keel.idempotency.IdempotencyKey;
import io.factorialsystems.keel.idempotency.IdempotencyStore;
import io.factorialsystems.keel.tenant.internal.persistence.IdempotencyKeyMapper;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * Control-plane {@link IdempotencyStore} over {@code catalog.idempotency_keys}. {@link #record}
 * runs in the caller's transaction (the same tx as the protected write), so a replay either sees
 * the stored outcome or, on a concurrent first run, hits the primary-key constraint.
 */
@Component
class CatalogIdempotencyStore implements IdempotencyStore {

  private final IdempotencyKeyMapper mapper;

  CatalogIdempotencyStore(IdempotencyKeyMapper mapper) {
    this.mapper = mapper;
  }

  @Override
  public Optional<String> findOutcome(IdempotencyKey key, String requestHash) {
    return Optional.ofNullable(mapper.findOutcome(key.value(), requestHash));
  }

  @Override
  public void record(IdempotencyKey key, String requestHash, String outcome) {
    mapper.insert(key.value(), requestHash, outcome);
  }

  @Override
  public String reserve(IdempotencyKey key, String requestHash, String proposedOutcome) {
    mapper.insertIfAbsent(key.value(), requestHash, proposedOutcome);
    String stored = mapper.findOutcome(key.value(), requestHash);
    if (stored == null) {
      // The key exists but with a different request hash -> reused for a different request.
      throw new IdempotencyConflictException(key);
    }
    return stored;
  }
}
