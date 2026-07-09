package io.factorialsystems.keel.ledger.internal;

import io.factorialsystems.keel.idempotency.IdempotencyConflictException;
import io.factorialsystems.keel.idempotency.IdempotencyKey;
import io.factorialsystems.keel.idempotency.IdempotencyStore;
import io.factorialsystems.keel.ledger.internal.persistence.TenantIdempotencyKeyMapper;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * Data-plane {@link IdempotencyStore} over the tenant schema's {@code idempotency_keys}. The
 * reserved row commits or rolls back with the posting transaction, so a replay either sees the
 * stored outcome or re-runs cleanly (FR-2.8.1/2).
 */
@Component
class TenantSchemaIdempotencyStore implements IdempotencyStore {

  private final TenantIdempotencyKeyMapper mapper;

  TenantSchemaIdempotencyStore(TenantIdempotencyKeyMapper mapper) {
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
