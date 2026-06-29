package io.factorialsystems.keel.idempotency;

/** An idempotency key was reused for a different request (different request hash). HTTP 409. */
public class IdempotencyConflictException extends RuntimeException {
  public IdempotencyConflictException(IdempotencyKey key) {
    super("idempotency key already used for a different request: " + key.value());
  }
}
